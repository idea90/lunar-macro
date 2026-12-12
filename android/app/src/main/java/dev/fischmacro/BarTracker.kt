package dev.fischmacro

import kotlin.math.abs

/**
 * "Smart" reel bar reading (setting barTracking=smart): follows the bar through one reel round instead
 * of reading it fresh every frame. Plain Kotlin on [Pixels] (tested by BarTrackerTest).
 *
 * Measured on ~16k logged reel frames (tune/bar_motion.py, 2026-12-02):
 *  - the bar's speed change over 150 ms matches our hold/release 0.10 s earlier 97% of the time,
 *    but proving it takes 2+ s per round (steady pulses hover; the bar rests on track ends);
 *  - the physics prediction is off by <= 0.015 screen widths 150 ms ahead (99th percentile).
 *
 * Each frame:
 *  1. Classic reading (ReelReader, the config's colours). Accepted while its position agrees with the
 *     physics prediction (within [JUMP]). The round's bar width (median of recent classic widths) is
 *     only used for the box search and gap filling.
 *  2. Otherwise a box of the round's bar width is slid around the prediction and scored by colour
 *     (bar pixels inside / glowing edges at its ends), shape (brightness steps at both ends on 3 rows)
 *     and motion (pixels changed where the ends moved). A good box is accepted.
 *  3. Otherwise the prediction fills the gap for up to [GAP_MS]; after that it searches afresh.
 *  4. In the background it checks that the bar moves with our presses. It only logs this, and when the
 *     reading clearly ISN'T following our presses it searches afresh. It never ends a reel by itself.
 */
class BarTracker(private val xs: Float, private val xe: Float, private val accelHold: Float,
                 private val accelRelease: Float, private val latency: Float) {
    private var bar = 0f; private var vel = 0f; private var width = 0f; private var fish = 0f
    private var lastNs = 0L                   // time of the last frame handled
    private var goodNs = 0L                   // time of the last accepted reading (0 = none: search afresh)
    private val widths = ArrayDeque<Float>()  // recent classic widths: the round's bar width is their median
    private val holds = ArrayDeque<Pair<Long, Boolean>>()   // (time, holding) sent
    private val samples = ArrayDeque<Triple<Long, Float, Float>>()   // accepted (time, bar, width)
    private val checks = ArrayDeque<Boolean>()
    private val recent = ArrayDeque<Pair<Long, Float>>()     // last accepted (time, bar), for the speed
    private var prevLum: IntArray? = null; private var prevX0 = 0

    /** Blade Of Glorp's laser strike (LaserWatch): the bar shrinks to ~1/3 for ~0.3 s and the beam can wash it
     *  out, so coast on the prediction for up to [gapMs] and don't let those readings change the locked width. */
    var gapMs = GAP_MS
    var freezeWidth = false
    /** A screen flash (FlashWatch): don't read this frame, coast on the prediction and keep the last fish. */
    var blind = false
    /** Another way to read the bar centre near the prediction (arg), null = not seen. While set, it replaces the
     *  colour and box readings (Noiseform zones: ZoneWatch.readEnds). */
    var altRead: ((Pixels, Float) -> Float?)? = null

    /** For the log: where the reading came from, its score and the press check. */
    var info = ""; private set

    private val lockedWidth get() = if (widths.size < 3) Float.NaN else widths.sorted()[widths.size / 2]

    /** Feed one frame taken at [nowNs]; [holding] = what we're sending now. Same result type as ReelReader. */
    fun update(f: Pixels, nowNs: Long, holding: Boolean): ReelReader.Reel? {
        holds.addLast(nowNs to holding)
        while (holds.size > 2 && holds[1].first < nowNs - 1_000_000_000L) holds.removeFirst()
        if (blind && goodNs != 0L) {
            val dtB = if (lastNs == 0L) 0f else (nowNs - lastNs) / 1e9f
            lastNs = nowNs
            val p = predict(dtB, nowNs)
            bar = p; vel = predVel; goodNs = nowNs     // keep following, so the reading after the flash is checked against this
            info = "src=blind"
            return ReelReader.Reel(fish, p, if (lockedWidth.isNaN()) width else lockedWidth)
        }
        val alt = altRead
        if (alt != null && goodNs != 0L) {
            // Noiseform zones: colour reading breaks (and the box search locked onto a zone, live 2026-12-08), so
            // read the bar by its end lines near the prediction; between readings, coast on the prediction.
            val dtA = if (lastNs == 0L) 0f else (nowNs - lastNs) / 1e9f
            lastNs = nowNs
            val p = predict(dtA, nowNs)
            val ww = if (lockedWidth.isNaN()) width else lockedWidth
            val x = alt(f, p)
            if (x != null) { accept(ReelReader.Reel(fish, x, ww), nowNs, false); info = "src=ends"; return ReelReader.Reel(fish, x, ww) }
            bar = p; vel = predVel; goodNs = nowNs
            info = "src=pred"
            return ReelReader.Reel(fish, p, ww)
        }
        val row = Row(f)
        val classic = ReelReader.read(f, xs, xe)
        val fishNow = classic?.fish ?: ReelReader.findFish(f, xs, xe)
        val dt = if (lastNs == 0L) 0f else (nowNs - lastNs) / 1e9f
        lastNs = nowNs
        val w = lockedWidth
        var src: String; var score = 0f
        val out: ReelReader.Reel?

        val following = goodNs != 0L && nowNs - goodNs <= gapMs * 1_000_000L
        val pred = if (following) predict(dt, nowNs) else Float.NaN
        // Position only: the width really changes (the bar grows in at round start), and rejecting on
        // width threw away good readings in 2-60% of logged frames.
        if (following && classic != null && abs(classic.bar - pred) <= JUMP) {
            out = classic; src = "classic"; score = row.score(classic.bar, classic.barWidth)
        } else if (following) {
            val ww = if (w.isNaN()) width else w
            val fx = fishNow ?: fish                                            // a flash can hide the fish too
            // A box only with the fish line visible: after a catch the fish is gone, and boxes found "bar
            // ends" in the scenery forever (ghost reels of 3-16 s, Masterline video 2026-12-02).
            val best = if (fishNow != null) row.search(pred - SEARCH, pred + SEARCH, ww) else null
            if (best != null && best.second >= ACCEPT) { out = ReelReader.Reel(fx, best.first, ww); src = "box"; score = best.second }
            else { out = ReelReader.Reel(fx, pred, ww); src = "pred" }         // gap fill (not accepted)
        } else if (classic != null) {
            out = classic; src = "find"; score = row.score(classic.bar, classic.barWidth)          // search afresh: colour
        } else if (!w.isNaN() && fishNow != null) {
            val best = row.search(xs + w / 2, xe - w / 2, w)                                    // ...or shape, if the width is known
            out = best?.takeIf { it.second >= ACCEPT_FIND }?.let { ReelReader.Reel(fishNow, it.first, w) }
            src = if (out != null) "find-box" else "none"; score = best?.second ?: 0f
        } else { out = null; src = "none" }

        if (out != null && src != "pred") accept(out, nowNs, (src == "classic" || src == "find") && !freezeWidth)
        else if (out != null) { bar = out.bar; vel = predVel }     // keep coasting on the prediction
        if (out != null) fish = out.fish
        row.keep()
        val proof = proofStep(nowNs)
        info = "src=$src conf=%.2f lock=%s proved=%s".format(score, if (w.isNaN()) "-" else "%.3f".format(w), proof)
        return out
    }

    private var predVel = 0f

    /** Physics: where the bar is now, from its last position/speed and the presses it's reacting to. */
    private fun predict(dt: Float, nowNs: Long): Float {
        var p = bar; var v = vel; var t = 0f
        val stepS = 0.005f
        while (t < dt) {
            val h = holdAt(nowNs - ((dt - t) * 1e9f).toLong() - (latency * 1e9f).toLong())
            val s = minOf(stepS, dt - t)
            v += (if (h) accelHold else -accelRelease) * s; p += v * s; t += s
            val lo = xs + width / 2; val hi = xe - width / 2
            if (p < lo) { p = lo; v = 0f }; if (p > hi) { p = hi; v = 0f }
        }
        predVel = v
        return p
    }

    private fun holdAt(t: Long): Boolean { var h = holds.first().second; for ((ti, hi) in holds) { if (ti > t) break; h = hi }; return h }

    private fun accept(r: ReelReader.Reel, nowNs: Long, fromClassic: Boolean) {
        if (goodNs == 0L || nowNs - goodNs > gapMs * 1_000_000L) recent.clear()   // searching afresh
        recent.addLast(nowNs to r.bar); if (recent.size > 4) recent.removeFirst()
        // Speed = slope over accepted readings only. (Measuring against a predicted position after a gap
        // gave speed spikes that made the next prediction miss: a loop of rejected good readings.)
        val (t0, b0) = recent.first()
        vel = if (recent.size >= 2 && nowNs > t0) (r.bar - b0) / ((nowNs - t0) / 1e9f) else 0f
        bar = r.bar; width = r.barWidth; goodNs = nowNs
        if (fromClassic) { widths.addLast(r.barWidth); if (widths.size > 9) widths.removeFirst() }
        samples.addLast(Triple(nowNs, r.bar, r.barWidth))
        while (samples.size > 2 && samples.first().first < nowNs - 600_000_000L) samples.removeFirst()
    }

    /** Does the bar follow our presses? Logs "agree/checks"; a clear no makes it search afresh. */
    private fun proofStep(nowNs: Long): String {
        val s = samples; val i = s.lastIndex
        if (i >= 8) run {
            if (s[i].first != nowNs) return@run
            var j = i; while (j > 0 && s[j].first > nowNs - PROOF_WIN_NS) j--
            if (j < 3 || i - j < 3) return@run
            for (k in j - 3..i) if (s[k].second - s[k].third / 2 < xs + 0.01f || s[k].second + s[k].third / 2 > xe - 0.01f) return@run
            fun v(k: Int) = (s[k].second - s[k - 3].second) / ((s[k].first - s[k - 3].first) / 1e9f)
            val dv = v(i) - v(j)
            val lat = (latency * 1e9f).toLong()
            val duty = (0 until 8).count { holdAt(nowNs - lat - PROOF_WIN_NS + it * PROOF_WIN_NS / 7) } / 8f
            if (duty in 0.2f..0.8f || abs(dv) < 0.02f) return@run
            checks.addLast((dv > 0) == (duty > 0.8f)); if (checks.size > 30) checks.removeFirst()
            if (checks.size >= 10 && checks.count { it } < 0.4f * checks.size) {
                // The reading isn't following our presses: not the bar. Search afresh (never ends the reel).
                checks.clear(); widths.clear(); goodNs = 0L
                return "NO"
            }
        }
        return if (checks.isEmpty()) "-" else "${checks.count { it }}/${checks.size}"
    }

    /** The reel rows of one frame, with the scoring used for boxes. */
    private inner class Row(val f: Pixels) {
        val y = ((if (ReelReader.lastRowY > 0f) ReelReader.lastRowY else Settings.reelY) * f.h).toInt().coerceIn(0, f.h - 1)   // the row that read the bar
        val rows = intArrayOf(y, (y + 0.0056f * f.h).toInt().coerceAtMost(f.h - 1), (y + 0.011f * f.h).toInt().coerceAtMost(f.h - 1))
        val x0 = (xs * f.w).toInt(); val x1 = (xe * f.w).toInt().coerceAtMost(f.w - 1)
        val lum = IntArray(x1 - x0 + 1) { lum(f.pixel(x0 + it, y)) }
        val byEdges = Settings.barByEdges
        val edgeColors = Settings.barEdgeColor
        val bright = Settings.barBrightness; val red = Settings.barRedness; val dark = Settings.barByDark; val pale = Settings.barByPale; val warm = Settings.barByWarm; val lavender = Settings.barByLavender
        /** Prefix sums of "bar pixel" on the centre row (brightness mode). */
        val barPre = IntArray(lum.size + 1).also { p ->
            for (i in lum.indices) p[i + 1] = p[i] + if (!byEdges && ReelReader.barPixel(f.pixel(x0 + i, y), bright, red, dark, pale, warm, lavender)) 1 else 0
        }

        fun lum(c: Int) = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)

        /** Brightness step at x on row [r] (best within +-3 px). */
        fun step(x: Int, r: Int): Int {
            var best = 0
            for (k in x - 3..x + 3) {
                val a = (k - 3).coerceIn(0, f.w - 1); val b = (k + 3).coerceIn(0, f.w - 1)
                best = maxOf(best, abs(lum(f.pixel(b, r)) - lum(f.pixel(a, r))))
            }
            return best
        }

        fun shape(x: Int): Float { val v = rows.map { step(x, it) }.sorted()[1]; return minOf(1f, v / 100f) }

        fun colour(a: Int, b: Int): Float {
            if (!byEdges) {
                val ia = (a - x0).coerceIn(0, lum.size); val ib = (b - x0).coerceIn(0, lum.size)
                return if (ib <= ia) 0f else (barPre[ib] - barPre[ia]).toFloat() / (ib - ia)
            }
            fun edgeNear(x: Int) = (x - 8..x + 8).any { k -> k in 0 until f.w && edgeColors.any { (c, t) -> matches(f.pixel(k, y), c, t) } }
            return (if (edgeNear(a)) 0.5f else 0f) + (if (edgeNear(b)) 0.5f else 0f)
        }

        /** Pixels changed since the last frame where the ends moved (0.5 when the bar barely moved). */
        fun motion(a: Int, b: Int): Float {
            val prev = prevLum ?: return 0.5f
            val oldA = ((bar - width / 2) * f.w).toInt()
            if (abs(a - oldA) < 3) return 0.5f
            var n = 0; var changed = 0
            for (x in minOf(a, oldA)..maxOf(a, oldA)) for (xx in intArrayOf(x, x + (b - a))) {
                val i = xx - x0; val pi = xx - prevX0
                if (i !in lum.indices || pi !in prev.indices) continue
                n++; if (abs(lum[i] - prev[pi]) > 30) changed++
            }
            return if (n == 0) 0.5f else changed.toFloat() / n
        }

        /** Box score 0..1. [needEnds]: both ends must show a brightness step, or it scores 0 (a box
         *  half over the bar has bar colour inside but no edges at its ends). */
        fun score(centre: Float, w: Float, needEnds: Boolean = false): Float {
            val a = ((centre - w / 2) * f.w).toInt(); val b = ((centre + w / 2) * f.w).toInt()
            val sa = shape(a); val sb = shape(b)
            if (needEnds && minOf(sa, sb) < MIN_END_SHAPE) return 0f
            return 0.45f * colour(a, b) + 0.35f * (sa + sb) / 2 + 0.2f * motion(a, b)
        }

        /** Best box of width [w] with its centre in [from]..[to] (2 px steps): (centre, score). */
        fun search(from: Float, to: Float, w: Float): Pair<Float, Float>? {
            val lo = maxOf(from, xs + w / 2); val hi = minOf(to, xe - w / 2)
            if (hi < lo) return null
            var best: Pair<Float, Float>? = null
            var c = lo
            while (c <= hi) { val s = score(c, w, needEnds = true); if (best == null || s > best.second) best = c to s; c += 2f / f.w }
            return best
        }

        fun keep() { prevLum = lum; prevX0 = x0 }
    }

    companion object {
        const val JUMP = 0.03f          // classic reading this far from the prediction = a misread (logs: 0-0.9% of frames)
        const val SEARCH = 0.035f       // box search +- this around the prediction
        const val ACCEPT = 0.4f         // box score to accept while following (shape alone can pass: colour may be what failed)
        const val ACCEPT_FIND = 0.75f   // box score to accept with no prediction (stricter)
        const val MIN_END_SHAPE = 0.25f // a box needs a step of R+G+B >= 25 at both ends (Glorp's dark bar: ~30)
        const val GAP_MS = 150L         // fill gaps with the prediction this long, then search afresh
        const val PROOF_WIN_NS = 150_000_000L
    }
}

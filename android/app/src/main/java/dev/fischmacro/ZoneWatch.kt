package dev.fischmacro

import kotlin.math.abs

/**
 * Noiseform's zones (wiki + hand videos tune/noiseform/nf_hand*.mp4, 2026-12-08).
 * A warning flashes 3 times ~0.3 s apart at (0.50, 0.57): a black triangle, a see-through white square or a solid
 * green circle, each with a "!". ~1 s after the 1st flash three zones (~0.041 w each, random order and place) appear
 * on the track: a black block with a white ▲, a grey-white hatched block with a white □, a green hatched block with
 * a white ●. A beam strikes all three 3.0-3.1 s after the 1st flash (9/9 events): the bar covering the zone shaped
 * like the warning = +20% progress (covering others too still counts), a wrong one = -28% control.
 * Feed every frame; while [target] is set, steer the bar's centre onto it.
 */
class ZoneWatch(private val rowY: Float, private val xStart: Float, private val xEnd: Float) {
    enum class Kind { TRIANGLE, SQUARE, CIRCLE }

    private var firstNs = 0L
    private var lastFlashNs = 0L
    private var lit = false
    private val votes = IntArray(3)
    private val base = FloatArray(3)   // running level of the three signals between flashes
    private var baseSet = false

    /** The warning's shape (majority of its flashes), once one was seen. */
    val kind: Kind? get() = if (firstNs == 0L) null else Kind.entries[votes.indices.maxBy { votes[it] }]
    /** Centre (fraction of width) of the zone to cover, once the zones are found. */
    var target: Float? = null; private set
    /** Zone centres found (▲, □, ●), for logs. */
    var zones: FloatArray? = null; internal set
    /** From the 1st flash until just after the strike. */
    val active get() = firstNs != 0L
    var strikeNs = 0L; private set

    fun update(f: Pixels, nowNs: Long) {
        if (firstNs != 0L && nowNs > strikeNs + AFTER_STRIKE_NS) reset()
        val s = signals(f)
        if (!baseSet) { s.copyInto(base); baseSet = true }
        // How far each signal is past its threshold, relative to the running level (1 = just at it).
        val score = floatArrayOf((base[0] - s[0]) / DARK_DROP, (s[1] - base[1]) / WHITE_RISE, (s[2] - base[2]) / GREEN_RISE)
        val best = score.indices.maxBy { score[it] }
        val on = score[best] >= 1f
        // Ignore flashes around the strike: the beams are white columns that can cross the warning box.
        val quiet = firstNs != 0L && nowNs > strikeNs - BEAM_GUARD_NS
        if (on && !lit && !quiet) {
            if (firstNs == 0L || nowNs - lastFlashNs > MAX_GAP_NS && nowNs > strikeNs) {
                reset(); firstNs = nowNs; strikeNs = nowNs + STRIKE_AFTER_FIRST_NS
            }
            votes[best]++; lastFlashNs = nowNs
        }
        lit = on
        if (!on) for (i in 0..2) base[i] += BASE_RATE * (s[i] - base[i])
        if (firstNs != 0L && nowNs - firstNs >= ZONES_AFTER_NS && nowNs < strikeNs) {
            val z = findZones(f)
            if (z != null) {
                zones = z
                target = z[kind!!.ordinal]
            }
        }
    }

    private fun reset() {
        firstNs = 0L; strikeNs = 0L; votes.fill(0); target = null; zones = null
    }

    /**
     * Warning-disc signals, in Kind order: mean brightest channel (the see-through black triangle DARKENS the box,
     * it isn't always below a fixed level), mean darkest channel (the see-through square whitens it; in one scene it
     * was only ~192, so a fixed "white" cut missed it), share of green points (circle).
     */
    fun signals(f: Pixels): FloatArray {
        val cx = CX * f.w; val cy = CY * f.h; val r = R * f.h; val step = r / 6
        var n = 0; var bright = 0L; var low = 0L; var ci = 0
        var dy = -r
        while (dy <= r) {
            var dx = -r
            while (dx <= r) {
                if (dx * dx + dy * dy <= r * r) {
                    val x = (cx + dx).toInt(); val y = (cy + dy).toInt()
                    if (x in 0 until f.w && y in 0 until f.h) {
                        n++
                        val c = f.pixel(x, y)
                        val rr = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
                        bright += maxOf(rr, g, b)
                        low += minOf(rr, g, b)
                        if (g > 190 && rr < 140 && g - rr > 80) ci++
                    }
                }
                dx += step
            }
            dy += step
        }
        if (n == 0) return FloatArray(3)
        return floatArrayOf(bright.toFloat() / n, low.toFloat() / n, ci.toFloat() / n)
    }

    /**
     * The three zone centres on the track row, ordered ▲, □, ●, or null unless exactly three icons are found and
     * their surroundings rank cleanly: ▲ is the darkest, ● the greener of the other two (ranking, not fixed
     * colours: the bar's see-through fill tints whatever it covers).
     */
    fun findZones(f: Pixels): FloatArray? {
        val y = (rowY * f.h).toInt()
        val x0 = (xStart * f.w).toInt(); val x1 = (xEnd * f.w).toInt()
        val maxGap = (ICON_GAP * f.w).toInt().coerceAtLeast(1)
        val icons = ArrayList<Float>()
        var runStart = -1; var runEnd = -1
        fun close() {
            if (runStart < 0) return
            val wd = (runEnd - runStart + 1).toFloat() / f.w
            if (wd in ICON_MIN_W..ICON_MAX_W) icons.add((runStart + runEnd) / 2f / f.w)
            runStart = -1
        }
        for (x in x0..x1) {
            val c = f.pixel(x, y)
            val mn = minOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)
            if (mn >= ICON_WHITE) {
                if (runStart >= 0 && x - runEnd > maxGap) close()
                if (runStart < 0) runStart = x
                runEnd = x
            }
        }
        close()
        if (icons.size != 3) return null
        // surroundings of each icon: mean brightest channel and mean green excess, beside the icon (not on it)
        val dark = FloatArray(3); val green = FloatArray(3)
        val dyMax = (NEAR_H * f.h).toInt(); val dyStep = (dyMax / 3).coerceAtLeast(1)
        for ((i, cx) in icons.withIndex()) {
            var n = 0; var sumMax = 0; var sumG = 0
            for (side in intArrayOf(-1, 1)) {
                var off = NEAR_IN
                while (off <= NEAR_OUT) {
                    val x = ((cx + side * off) * f.w).toInt()
                    var dy = -dyMax
                    while (dy <= dyMax) {
                        val yy = y + dy
                        if (x in 0 until f.w && yy in 0 until f.h) {
                            val c = f.pixel(x, yy)
                            val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
                            sumMax += maxOf(r, g, b); sumG += g - maxOf(r, b); n++
                        }
                        dy += dyStep
                    }
                    off += NEAR_STEP
                }
            }
            dark[i] = sumMax.toFloat() / n; green[i] = sumG.toFloat() / n
        }
        val tri = dark.indices.minBy { dark[it] }
        val rest = (0..2).filter { it != tri }
        val circ = rest.maxBy { green[it] }
        val sq = rest.first { it != circ }
        // must be clearly apart, or it's not the zones (or the bar hides one)
        if (dark[sq] - dark[tri] < MIN_DARK_GAP || green[circ] - green[sq] < MIN_GREEN_GAP) return null
        return floatArrayOf(icons[tri], icons[sq], icons[circ])
    }

    /**
     * The bar's centre while the zones are up, from its two end lines: thin near-black columns through the whole
     * inside of the track (full-res live video 2026-12-08: R+G+B ~25 over rows 0.82-0.852 h; track ~170, bar fill
     * 200-430, fish line ~100+). Thin only: the ▲ zone is a wide dark block (an end line touching it merges into it = not seen).
     * Picks the pair one bar width apart (0.1145 w seen) nearest [pred]; null if there's none or it's not clear-cut.
     * shortcut: needs both ends visible; one end hidden in the ▲ zone or by the player's hair = no reading (coast).
     */
    fun readEnds(f: Pixels, pred: Float): Float? {
        val y0 = (ENDS_TOP * f.h).toInt(); val y1 = (ENDS_BOTTOM * f.h).toInt(); val dy = ((y1 - y0) / 11).coerceAtLeast(1)
        val x0 = (xStart * f.w).toInt(); val x1 = (xEnd * f.w).toInt()
        val maxRun = (ENDS_MAX_W * f.w).toInt().coerceAtLeast(1)
        val caps = ArrayList<Float>()
        var run = -1
        for (x in x0..x1 + 1) {
            var dark = false
            if (x <= x1) {
                var n = 0; var d = 0; var y = y0
                while (y <= y1) { val c = f.pixel(x, y); if ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF) < ENDS_DARK) d++; n++; y += dy }
                dark = d >= n * ENDS_SHARE
            }
            if (dark && run < 0) run = x
            if (!dark && run >= 0) {
                val cx = (run + x - 1) / 2f / f.w
                if (x - run <= maxRun) caps.add(cx)
                run = -1
            }
        }
        val cands = ArrayList<Pair<Float, Float>>()   // (mid, cost)
        for (i in caps.indices) for (j in i + 1 until caps.size) {
            val w = caps[j] - caps[i]
            if (w !in ENDS_MIN_W..ENDS_MAX_PAIR) continue
            val mid = (caps[i] + caps[j]) / 2
            if (abs(mid - pred) > ENDS_REACH) continue
            cands.add(mid to abs(mid - pred) + 2 * abs(w - BAR_W))
        }
        val best = cands.minByOrNull { it.second } ?: return null
        // A rival pair somewhere else about as likely (an end line next to the ▲ zone's dark edge makes a fake pair
        // one bar width further): no reading beats a wrong one, the tracker coasts until it's clear. (Pairs at the
        // same spot are one end line seen as two touching runs - not rivals.)
        val rival = cands.filter { abs(it.first - best.first) > ENDS_SAME }.minByOrNull { it.second }
        return if (rival != null && rival.second - best.second < ENDS_CLEAR) null else best.first
    }

    companion object {
        const val BAR_W = 0.1145f              // bar box width, end line to end line (live video)
        const val ENDS_TOP = 0.82f; const val ENDS_BOTTOM = 0.852f
        const val ENDS_DARK = 75; const val ENDS_SHARE = 0.85f
        const val ENDS_MAX_W = 0.006f          // an end line is ~4-8 px (full res); wider dark = a zone or hair
        const val ENDS_MIN_W = 0.07f; const val ENDS_MAX_PAIR = 0.125f   // the bar may shrink after a wrong zone (-28% control)
        const val ENDS_REACH = 0.15f           // the prediction drifted ~0.13 off in the first live run
        const val ENDS_CLEAR = 0.03f           // the best pair must beat a rival elsewhere by this much
        const val ENDS_SAME = 0.02f
        const val CX = 0.5f; const val CY = 0.57f; const val R = 0.07f   // warning disc (R of height); shapes ~0.12 h radius
        // A flash = a jump from the running level (14 hand-video events at 10 fps; quiet frames' worst in brackets):
        const val DARK_DROP = 70f              // triangle: mean brightness -101 (caught mid-fade)..-180 (quiet: -18)
        const val WHITE_RISE = 45f            // square: mean darkest channel +78..+100 (others <= +5, quiet <= +27)
        const val GREEN_RISE = 0.30f           // circle: green share +0.82..+0.92 (quiet: +0.12)
        const val BASE_RATE = 0.1f
        const val MAX_GAP_NS = 700_000_000L    // flashes come ~0.3 s apart
        const val STRIKE_AFTER_FIRST_NS = 3_050_000_000L  // beam 3.0-3.1 s after the 1st flash (9/9 events)
        const val ZONES_AFTER_NS = 600_000_000L          // zones show ~1 s after the 1st flash; look from 0.6 s
        const val AFTER_STRIKE_NS = 250_000_000L
        const val BEAM_GUARD_NS = 300_000_000L
        const val ICON_WHITE = 190
        const val ICON_GAP = 0.003f            // white pixels this close belong to one icon
        const val ICON_MIN_W = 0.0015f; const val ICON_MAX_W = 0.014f
        const val NEAR_IN = 0.007f; const val NEAR_OUT = 0.017f; const val NEAR_STEP = 0.002f  // beside the icon, inside the ~0.041 w zone
        const val NEAR_H = 0.008f
        const val MIN_DARK_GAP = 25f
        const val MIN_GREEN_GAP = 15f
        // The bar can't be read reliably while the zones are up (half-res videos: ~1 frame in 10): the tracker coasts
        // on its physics prediction, corrected by the readings that do come through.
        // shortcut: coasting only, no zone-time bar reader; build one from full-res frames if live runs miss zones.
        const val GAP_MS = 2500L
    }
}

package dev.fischmacro

import kotlin.math.abs

/**
 * MiguRod with its Mastery Enhancement (wiki fischipedia.org/wiki/MiguRod + hand video tune/migurod/migu_hand1.mp4,
 * 2026-12-09).
 * Chimera's Wrath: 4 "!" marks appear on the track one after another (~0.1-0.2 s apart) and a slash hits each one
 * ~0.7 s after it appeared; a slash that lands on the bar cuts it, every dodge = +1%. The marks have a near-pure
 * dark-red outline (R 55-110, G and B ~0) that nothing else around the track has. [dodgeTarget] = where the bar
 * should go so it covers none of the marks about to be hit, as close to the fish as possible.
 * Dodging all of them starts the Retaliatory Counterattack: an Undertale attack meter (red, mid-screen) with a white
 * line sweeping across it in ~1 s (either way); a tap when the line is on the centre diamond = up to +20% progress
 * (less the further off; half if the fish is outside the bar). [update] returns true once per meter: tap now.
 */
class MiguWatch(private val xs: Float, private val xe: Float, private val leadMs: Long) {
    private class Mark(var x: Float, val seenNs: Long)
    private val marks = ArrayList<Mark>()
    private val gone = ArrayList<Pair<Float, Long>>()
    private val widths = ArrayDeque<Pair<Long, Float>>()   // recent bar widths: the dodge uses the largest   // struck marks: ignore the slash debris at that spot for a while

    private var meterNs = 0L          // meter first seen (0 = none)
    private var lastMeterNs = 0L
    private var tapped = false
    private val cursor = ArrayDeque<Pair<Long, Float>>()

    /** For the log. */
    val markXs: List<Float> get() = marks.map { it.x }
    val meter get() = meterNs != 0L
    var cursorX = Float.NaN; private set

    /** Feed every reel frame. True once per counterattack meter: tap TAP now. */
    fun update(f: Pixels, nowNs: Long): Boolean {
        updateMarks(f, nowNs)
        return updateMeter(f, nowNs)
    }

    // ---- Chimera's Wrath --------------------------------------------------------------------------------------

    private fun updateMarks(f: Pixels, nowNs: Long) {
        marks.removeAll { nowNs - it.seenNs > STRIKE_NS + AFTER_NS }.also { }
        gone.removeAll { nowNs - it.second > DEBRIS_NS }
        for (x in findMarks(f)) {
            val m = marks.firstOrNull { abs(it.x - x) < SAME }
            if (m != null) { m.x = x; continue }
            if (gone.any { abs(it.first - x) < SAME }) continue
            marks += Mark(x, nowNs)
        }
        for (m in marks) if (nowNs - m.seenNs > STRIKE_NS) gone += m.x to nowNs
    }

    /** Centres (fractions of width) of the "!" marks: thin columns with dark-red outline pixels around the track. */
    fun findMarks(f: Pixels): List<Float> {
        val y0 = (MARK_Y0 * f.h).toInt(); val y1 = (MARK_Y1 * f.h).toInt(); val dy = maxOf(1, (2 * f.h / 1080f).toInt())
        val x0 = ((xs - 0.01f) * f.w).toInt().coerceAtLeast(0); val x1 = ((xe + 0.01f) * f.w).toInt().coerceAtMost(f.w - 1)
        val out = ArrayList<Float>()
        var runStart = -1; var runEnd = -1
        val gap = maxOf(2, (MARK_GAP * f.w).toInt()); val maxW = (MARK_MAX_W * f.w).toInt()
        fun close() { if (runStart >= 0 && runEnd - runStart <= maxW) out += (runStart + runEnd) / 2f / f.w; runStart = -1 }
        for (x in x0..x1) {
            var n = 0; var y = y0
            while (y <= y1) {
                val c = f.pixel(x, y); val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
                if (r > 30 && g < 20 && b < 20) n++
                y += dy
            }
            if (n >= 2) { if (runStart >= 0 && x - runEnd > gap) close(); if (runStart < 0) runStart = x; runEnd = x }
        }
        close()
        return out
    }

    /**
     * Bar centre that keeps the bar (width [barW]) off every mark that will be struck soon, nearest to [fish]; null
     * when no mark is pending (follow the fish as usual).
     */
    fun dodgeTarget(fish: Float, barW: Float, nowNs: Long): Float? {
        // Only "free" dodges: the bar shifts but the fish stays inside it. Live runs: the harder the dodge, the slower
        // the reels (median 4.9 s / 6.4 s / 7.9 s, fish in bar 83/78/71%) - a dodge is +1%, the counterattack is
        // halved with the fish outside, while losing the fish costs more. Slashes aim near the fish, so a mark on the
        // fish just gets taken.
        // soonest strike first: the bar is ~43% of the track at the start of a reel, so 3-4 marks spread over it often
        // leave no spot clear of all of them (live run 1: the dodge then gave up). Clear as many of the earliest as
        // possible; the later ones get their turn as the earlier strikes pass.
        // Marks on the bar split its tan run, so the reading is often far too narrow right when they show (live run 2:
        // 119 of 177 marks, 0.06-0.09 read vs 0.152): use the widest of the last second (cuts shrink it for good).
        if (barW.isFinite() && barW > 0f) widths.addLast(nowNs to barW)
        while (widths.isNotEmpty() && nowNs - widths.first().first > WIDTH_NS) widths.removeFirst()
        val wide = widths.maxOfOrNull { it.second } ?: barW
        var pending = marks.filter { val dt = it.seenNs + STRIKE_NS - nowNs; dt > -AFTER_NS && dt < HORIZON_NS }
            .sortedBy { it.seenNs }
        if (pending.isEmpty()) return null
        val half = wide / 2 + MARGIN
        val lo = xs + wide / 2; val hi = xe - wide / 2
        val want = fish.coerceIn(lo, hi)
        val keep = (if (barW.isFinite() && barW > 0f) barW else wide) / 2 - KEEP   // the reading: errs narrow
        while (pending.isNotEmpty()) {
            val p = pending
            fun ok(c: Float) = p.none { abs(it.x - c) < half }
            if (ok(want)) return want
            // nearest allowed centre: the edges of the forbidden zones, inside the track
            val best = p.flatMap { listOf(it.x - half - 0.001f, it.x + half + 0.001f) }
                .filter { it in lo..hi && abs(it - fish) <= keep && ok(it) }.minByOrNull { abs(it - want) }
            if (best != null) return best
            pending = p.dropLast(1)                       // give up on the latest strike
        }
        return null
    }

    // ---- Retaliatory Counterattack ----------------------------------------------------------------------------

    private fun updateMeter(f: Pixels, nowNs: Long): Boolean {
        if (!meterShowing(f)) {
            if (meterNs != 0L && nowNs - lastMeterNs > METER_GONE_NS) { meterNs = 0L; tapped = false; cursor.clear(); cursorX = Float.NaN }
            return false
        }
        if (meterNs == 0L) { meterNs = nowNs; tapped = false; cursor.clear() }
        lastMeterNs = nowNs
        val x = cursorAt(f) ?: return false
        cursorX = x
        cursor.addLast(nowNs to x); while (cursor.size > 5) cursor.removeFirst()
        if (tapped || cursor.size < 3) return false
        val (t0, x0) = cursor.first()
        val v = (x - x0) / ((nowNs - t0) / 1e9f)                 // fraction of width per second
        if (abs(v) < MIN_SPEED) return false
        val toGo = (CENTRE - x) / v                              // seconds until it's on the diamond (< 0 = passed)
        if (toGo <= leadMs / 1000f && toGo > -PASSED_S) { tapped = true; return true }
        return false
    }

    /** The red meter is up: its red takes a good share of the box around the screen's middle. */
    fun meterShowing(f: Pixels): Boolean {
        val x0 = (0.30f * f.w).toInt(); val x1 = (0.70f * f.w).toInt(); val y0 = (0.59f * f.h).toInt(); val y1 = (0.70f * f.h).toInt()
        val step = maxOf(2, (6 * f.w / 2424f).toInt())
        var n = 0; var red = 0; var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) { val c = f.pixel(x, y); n++; if ((c shr 16 and 0xFF) > 200 && (c shr 8 and 0xFF) < 110 && (c and 0xFF) < 120) red++; x += step }
            y += step
        }
        return red >= n * METER_RED
    }

    /** The white line's x (fraction): the column with the most near-white pixels in the meter, skipping the diamond. */
    fun cursorAt(f: Pixels): Float? {
        val x0 = (0.30f * f.w).toInt(); val x1 = (0.70f * f.w).toInt(); val y0 = (0.60f * f.h).toInt(); val y1 = (0.69f * f.h).toInt()
        val skip = (DIAMOND_HALF * f.w).toInt(); val cx = (CENTRE * f.w).toInt(); val dy = maxOf(1, (2 * f.h / 1080f).toInt())
        var best = -1; var bestN = 0
        for (x in x0..x1) {
            if (abs(x - cx) <= skip) continue
            var n = 0; var y = y0
            while (y <= y1) { val c = f.pixel(x, y); if (minOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF) > 215) n++; y += dy }
            if (n > bestN) { bestN = n; best = x }
        }
        return if (bestN * dy >= CURSOR_MIN * f.h) best.toFloat() / f.w else null
    }

    companion object {
        const val STRIKE_NS = 700_000_000L     // slash ~0.7 s after its mark appeared (hand video: 4/4)
        const val AFTER_NS = 150_000_000L      // keep clear a little past it
        const val HORIZON_NS = 900_000_000L    // marks this far ahead already count (all are, they're 0.7 s out)
        const val DEBRIS_NS = 400_000_000L
        const val WIDTH_NS = 1_000_000_000L
        const val KEEP = 0.015f                // the fish stays at least this far inside the bar while dodging
        const val SAME = 0.012f                // same mark if this close (width fraction)
        const val MARGIN = 0.012f              // keep the bar's ends this far off a mark
        // Only the track's own rows (~884-916): the "!" outline runs through them, while the fish pole's red knife icon
        // sits above the track and read as a mark at the fish (a first fix skipped marks near the fish - but slashes aim
        // near the fish, so the dodge then ignored the marks that mattered: bar cut to 0.04 in live run 1).
        const val MARK_Y0 = 0.815f; const val MARK_Y1 = 0.86f
        const val MARK_GAP = 0.003f; const val MARK_MAX_W = 0.015f
        const val METER_RED = 0.15f
        const val METER_GONE_NS = 300_000_000L
        const val CENTRE = 0.4997f             // the diamond (x 1211 of 2424)
        const val DIAMOND_HALF = 0.0085f
        const val CURSOR_MIN = 0.035f          // white run at least this tall (fraction of height)
        const val MIN_SPEED = 0.15f            // the line moves ~0.36 w/s
        const val PASSED_S = 0.03f
        const val TAP_X = 0.5f; const val TAP_Y = 0.42f; const val TAP_MS = 60L   // inside the TAP box
    }
}

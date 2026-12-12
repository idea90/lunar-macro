package dev.fischmacro

import kotlin.math.abs

/**
 * Maelstrom's charge meter (wiki + hand video tune/maelstrom/mael_hand2.mp4, 2026-12-11): a dark box right above the
 * bar with a dim purple line (74,79,128) that fills with bright lavender from the left while an input is held (full in
 * ~0.5 s, at a random rate; past 100% it drains). Letting go above 80% with the fish in the bar = +15% progress (25%:
 * fish frozen 2-4 s); letting go resets it. The user does short 0.4-0.7 s holds for it and reels in 4-5 s; the macro's
 * short steering pulses never charged it (7.4 s reels, first live run).
 * [step]: true = hold (charging), false = let go now, null = normal steering.
 */
class ChargeWatch(private val leadMs: Long) {
    var fill = Float.NaN; private set
    var charging = false; private set
    var releases = 0; private set
    private val hist = ArrayDeque<Pair<Long, Float>>()
    private var since = 0L
    private var cooldownUntil = 0L

    /** Meter fill 0..1 on row [METER_Y], searched around the bar (centre [cx], width [w]); null = no meter seen. */
    fun readFill(f: Pixels, cx: Float, w: Float): Float? {
        val y = (METER_Y * f.h).toInt()
        val x0 = ((cx - 0.75f * w) * f.w).toInt().coerceAtLeast(0); val x1 = ((cx + 0.75f * w) * f.w).toInt().coerceAtMost(f.w - 1)
        fun kind(x: Int): Char {
            val c = f.pixel(x, y); val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
            return when {
                b >= 230 && b - r >= 20 -> 'F'                         // the lavender fill
                b - r >= 35 && b in 100..170 && r + g + b < 420 -> 'L'   // the empty line
                r + g + b < 200 && b - r in 10..45 -> 'D'               // the box's dark border
                else -> '.'
            }
        }
        val k = CharArray(x1 - x0 + 1) { kind(x0 + it) }
        val minRun = maxOf(3, (BORDER_MIN * f.w).toInt())
        // left border: a dark run followed (within LOOK px: its edge is soft) by fill or line; right border: a dark run right after them
        var left = -1; var i = 0
        while (i < k.size && left < 0) {
            if (k[i] == 'D') { var j = i; while (j < k.size && k[j] == 'D') j++
                if (j - i >= minRun && (j until minOf(k.size, j + LOOK)).any { k[it] == 'F' || k[it] == 'L' }) left = j
                i = j } else i++
        }
        if (left < 0) return null
        var right = -1; i = k.size - 1
        while (i > left && right < 0) {
            if (k[i] == 'D') { var j = i; while (j > left && k[j] == 'D') j--
                if (i - j >= minRun && (maxOf(left, j - LOOK)..j).any { k[it] == 'F' || k[it] == 'L' }) right = j + 1
                i = j } else i--
        }
        if (right < 0 || right - left < INNER_MIN * f.w) return null
        val lineN = (left until right).count { k[it] == 'L' }; val fillN = (left until right).count { k[it] == 'F' }
        if (lineN + fillN < 0.5f * (right - left)) return null
        val end = (right - 1 downTo left).firstOrNull { k[it] == 'F' } ?: return 0f
        return ((end - left + 1).toFloat() / (right - left)).coerceIn(0f, 1f)
    }

    fun step(f: Pixels, nowNs: Long, fish: Float, bar: Float, barW: Float): Boolean? {
        val v = readFill(f, bar, barW)
        fill = v ?: Float.NaN
        if (v == null) { if (charging) { charging = false; cooldownUntil = nowNs + COOLDOWN_NS; return false }; return null }
        hist.addLast(nowNs to v); while (hist.size > 4) hist.removeFirst()
        val off = fish - bar                                     // + = fish right of the bar centre
        val inside = abs(off) < barW / 2 - EDGE
        if (charging) {
            val (t0, f0) = hist.first()
            val rate = if (nowNs > t0) (v - f0) / ((nowNs - t0) / 1e9f) else 0f
            val ahead = v + maxOf(rate, 0f) * leadMs / 1000f
            val done = v >= RELEASE_AT || (ahead >= TARGET && v >= MIN_FILL)
            if (done && inside) { charging = false; releases++; cooldownUntil = nowNs + COOLDOWN_NS; return false }
            if (!inside || nowNs - since > MAX_NS) { charging = false; cooldownUntil = nowNs + COOLDOWN_NS; return false }
            return true
        }
        // Holding pushes the bar right, so start with the fish at or right of its centre.
        if (nowNs >= cooldownUntil && off > START_LO * barW && off < START_HI * barW) {
            charging = true; since = nowNs; hist.clear(); hist.addLast(nowNs to v); return true
        }
        return null
    }

    companion object {
        const val METER_Y = 0.8f                 // row 864: the fill line (box rows ~850-878)
        const val BORDER_MIN = 0.004f            // the box's dark border, ~20 px wide
        const val INNER_MIN = 0.05f
        const val LOOK = 10
        const val TARGET = 0.86f                 // let go when it'll be about here (80% counts)
        const val RELEASE_AT = 0.82f
        const val MIN_FILL = 0.55f
        const val EDGE = 0.012f
        const val START_LO = -0.10f; const val START_HI = 0.30f
        const val MAX_NS = 1_500_000_000L
        const val COOLDOWN_NS = 300_000_000L
    }
}

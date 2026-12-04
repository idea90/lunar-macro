package dev.fischmacro

/**
 * Blade Of Glorp's laser (wiki + hand-played video 2026-12-04, tune/glorp/glorp_hand.mp4).
 * Every 2 s there's a 20% chance of a laser strike. The warning is a lime "!" disc at the screen centre that
 * flashes 4 times, 0.30-0.31 s apart, each flash visible only ~60 ms (so every frame must be checked).
 * The strike lands 0.33-0.37 s after the 4th flash (1.31-1.35 s after the 1st; ~60 ms later in the live run).
 * "-66% Control" = Fisch's bar-size stat: the bar SHRINKS to ~1/3 around its centre for ~0.3 s (input works
 * as normal), and the fish kept inside it gives +10% progress. The fish is 30% slower during the warning,
 * which is the time to park the bar on it. Live run 2026-12-04 (glorp_laser.mp4): 4/7 strikes kept (bar
 * stays lime); the old macro (glorp1.mp4) 2/3; by hand 3/3. The fish moves 0.03-0.04 during the strike vs
 * a shrunk half-width of ~0.021, so it's partly luck.
 */
class LaserWatch {
    enum class Phase { NONE, WARNING, STRIKE }

    private var firstNs = 0L
    private var lastNs = 0L
    private var flashes = 0
    private var lit = false
    private var strikeNs = 0L

    var phase = Phase.NONE; private set

    /** Feed every frame. Returns the phase at [nowNs]. */
    fun update(f: Pixels, nowNs: Long): Phase {
        val on = litShare(f) >= LIT
        if (on && !lit) {                                   // a new flash
            if (flashes == 0 || nowNs - lastNs > MAX_GAP_NS) { firstNs = nowNs; flashes = 0 }
            flashes++; lastNs = nowNs
            strikeNs = if (flashes >= 4) nowNs + AFTER_LAST_NS else firstNs + AFTER_FIRST_NS
        }
        lit = on
        phase = when {
            strikeNs == 0L -> Phase.NONE
            nowNs < strikeNs - STRIKE_EARLY_NS -> Phase.WARNING
            nowNs <= strikeNs + STRIKE_LEN_NS -> Phase.STRIKE
            else -> { strikeNs = 0L; flashes = 0; Phase.NONE }
        }
        return phase
    }

    /** Share of points in the centre disc that are the "!" lime. Video: 0.62-0.73 lit, <= 0.06 otherwise. */
    fun litShare(f: Pixels): Float {
        val cx = CX * f.w; val cy = CY * f.h; val r = R * f.h; val step = r / 5
        var n = 0; var hit = 0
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
                        if (g > 200 && rr in 141..234 && b < 150 && g - b > 90) hit++
                    }
                }
                dx += step
            }
            dy += step
        }
        return if (n == 0) 0f else hit.toFloat() / n
    }

    companion object {
        const val CX = 0.5f; const val CY = 0.556f; const val R = 0.10f   // the "!" disc (fractions; R of height)
        const val LIT = 0.35f
        const val MAX_GAP_NS = 600_000_000L       // flashes come 0.31 s apart; a longer gap starts a new warning
        const val AFTER_FIRST_NS = 1_330_000_000L // strike after the 1st flash (video: 1.31-1.35 s)
        const val AFTER_LAST_NS = 350_000_000L    // strike after the 4th flash (video: 0.33-0.37 s)
        const val STRIKE_EARLY_NS = 50_000_000L   // treat the strike as on a little early...
        const val STRIKE_LEN_NS = 400_000_000L    // ...and until 0.4 s after (0.3 s of low control + margin)
        const val GAP_MS = 450L                   // tracker may coast on its prediction this long (the beam washes out the bar)
        const val PARK_KD = 3f                    // extra damping while parking the bar during the warning
    }
}

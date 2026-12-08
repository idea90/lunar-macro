package dev.fischmacro

/**
 * Oppressor's falling spiked ball (2026-12-07). The parry only counts while the ball is falling onto the bar: in the
 * hand-played tune/oppressor/opp_hand2.mp4 the "PARRY!" flash comes during the fall or at contact (taps 0.04-0.11 s
 * before it), and the macro's taps in opp_macro3.mp4 (all MISS) came 0.2-0.3 s before the ball even started to
 * fall. The ball hangs in the sky for ~1 s after TAP HERE shows, then comes down in ~0.4 s as a dark streak hanging
 * from the sky whose lower end grows towards the bar (0.40 -> 0.83).
 *
 * Grid over the ball's area; background = the brightest each cell has been since [reset] (the camera is still in a
 * reel; whatever was dark there and moved on drops out); ball cells = much darker than that after removing the
 * frame's overall darkening (the scene dims around a projectile). Rows of ball cells form groups; a group must reach
 * into the sky (top <= [SKY]) and its lowest row must be ball-wide (<= [MAX_ROW_CELLS]). Rows dark almost across the
 * grid (> [MAX_CELLS]: the TAP HERE panel itself, dark bands) still join a group: in rec5 (2026-12-08) the ball's
 * streak hung below the panel and was dropped as "not in the sky", so that projectile got no tap.
 * Bottom = the lowest such group's lower edge. Tap when it has passed [TAP_Y], dropped [FALL_DROP] within
 * [FALL_WINDOW_MS], and its last [STEPS] steps were each a real small move down (a merge with a still dark patch
 * jumps; a still bottom doesn't move; a creeping dark shape is too slow). Python twin: tune/ball_sim.py
 * (MAXBG=1, TAPY=0.5, WMODE=3, K=2, WIDECONN=1, WIN=0.25, MINSTEP=0.01).
 * Replayed: hand2 4/5 tapped during the fall (0.10-0.27 s before the flash), macro3 2/4 just after the fall started,
 * none early, wherever the background starts.
 */
class BallWatch {
    private var bg: FloatArray? = null
    private val ht = LongArray(HIST); private val hb = FloatArray(HIST); private var hn = 0
    private var fired = false
    /** Lowest edge of the ball (screen fraction) in the last frame, or NaN. */
    var bottom = Float.NaN; private set

    fun reset() { bg = null; hn = 0; fired = false; bottom = Float.NaN }

    fun update(f: Pixels, nowNs: Long): Boolean {
        val g = FloatArray(NX * NY)
        for (j in 0 until NY) {
            val y = ((Y0 + (j + 0.5f) / NY * (Y1 - Y0)) * f.h).toInt().coerceIn(0, f.h - 1)
            for (i in 0 until NX) {
                val x = ((X0 + (i + 0.5f) / NX * (X1 - X0)) * f.w).toInt().coerceIn(0, f.w - 1)
                val c = f.pixel(x, y)
                g[j * NX + i] = ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)) / 3f
            }
        }
        val b = bg
        if (b == null) { bg = g; return false }
        // remove the frame's overall darkening (median of bg - g)
        val diff = FloatArray(g.size) { b[it] - g[it] }
        val shift = diff.copyOf().also { it.sort() }[diff.size / 2]
        val rowN = IntArray(NY)
        for (k in g.indices) {
            if (diff[k] - shift > DARKER && g[k] < DARK) rowN[k / NX]++
            if (g[k] > b[k]) b[k] = g[k]
        }
        // rows darker almost across the grid (the TAP HERE panel, a dark band) aren't ball, but they still connect a
        // ball hanging below them to the sky
        fun present(r: Int) = rowN[r] >= MIN_CELLS
        // groups of rows with ball cells (gaps of up to 3 rows); keep those reaching into the sky that end ball-wide
        var bot = Float.NaN
        var j = 0
        while (j < NY) {
            if (!present(j)) { j++; continue }
            val a = j; var last = j; var k = j + 1
            while (k < NY && k - last <= 3) { if (present(k)) last = k; k++ }
            j = last + 1
            if (last - a + 1 < MIN_ROWS) continue
            val top = Y0 + a.toFloat() / NY * (Y1 - Y0)
            if (top > SKY) continue
            if (rowN[last] > MAX_ROW_CELLS) continue     // its lower end must be ball-wide
            val lower = Y0 + (last + 1f) / NY * (Y1 - Y0)
            if (bot.isNaN() || lower > bot) bot = lower
        }
        bottom = bot
        if (bot.isNaN()) return false
        // history within the window
        var keep = 0
        for (k in 0 until hn) if (nowNs - ht[k] <= FALL_WINDOW_MS * 1_000_000L) { ht[keep] = ht[k]; hb[keep] = hb[k]; keep++ }
        hn = keep
        var go = false
        if (!fired && bot >= TAP_Y && hn >= STEPS) {
            var smooth = true
            for (s in 0 until STEPS) {
                val prev = hb[hn - STEPS + s]; val next = if (s == STEPS - 1) bot else hb[hn - STEPS + s + 1]
                val step = next - prev
                if (step < MIN_STEP || step > MAX_STEP) smooth = false
            }
            var dropped = false
            for (k in 0 until hn) if (hb[k] <= bot - FALL_DROP) dropped = true
            go = smooth && dropped
        }
        if (hn == HIST) { System.arraycopy(ht, 1, ht, 0, HIST - 1); System.arraycopy(hb, 1, hb, 0, HIST - 1); hn-- }
        ht[hn] = nowNs; hb[hn] = bot; hn++
        if (go) { fired = true; return true }
        return false
    }

    companion object {
        const val X0 = 0.28f; const val X1 = 0.74f; const val Y0 = 0.06f; const val Y1 = 0.84f
        const val NX = 139; const val NY = 105          // ~8 px cells at 2424x1080
        const val DARKER = 45f; const val DARK = 70f     // ball: this much darker than the scene, and dark
        const val MIN_CELLS = 3; const val MAX_CELLS = 45
        const val MIN_ROWS = 6
        const val SKY = 0.45f                            // the falling ball hangs from up here
        const val MAX_ROW_CELLS = 30
        const val TAP_Y = 0.50f                          // its lowest edge (the bar is at ~0.83)
        const val FALL_DROP = 0.10f; const val FALL_WINDOW_MS = 250L   // real falls: 1.3-2.7 h/s
        const val STEPS = 2; const val MIN_STEP = 0.01f; const val MAX_STEP = 0.08f
        const val HIST = 32
    }
}

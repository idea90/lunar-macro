package dev.fischmacro

/**
 * Oppressor's parry (wiki + full-res hand-played clip tune/oppressor/opp_full.mp4, 2026-12-04).
 * A projectile lands on a random spot of the track at the start of the reel and every 8-15 s (plus a bounce-back
 * after a successful parry). Parry = keep the bar on the landing marker and press the "Special Action" while it
 * glows; on mobile that's a "TAP HERE" box (x ~0.30-0.70, y ~0.22-0.52) shown while the ball flies.
 * Measured: the box shows 1.35-1.45 s before impact; the marker = white corner brackets closing in on a ◇ on the
 * track (~170 px -> ~68 px wide over ~1.2 s, then it vanishes = impact). The user taps once, 85-115 ms, about
 * 0-0.5 s before impact (clock-aligned), between bar presses. A miss costs control x0.85, progress x0.88 and a
 * 2 s bar stun, so it's worth the effort.
 *
 * Per frame: is the box showing (its thin bright top edge), where is the marker (the brackets' white pixels on
 * the track band). While the box shows, [target] = the marker, for the bar to sit on.
 * When to tap (2026-12-07): while the spiked ball is falling onto the bar ([BallWatch]). The user's parries
 * (opp_hand2.mp4) flash "PARRY!" during the fall or at contact; the old rule (tap when the brackets have closed on the
 * ◇) came 0.2-0.3 s before the ball even started to fall and was a MISS 4/4 live (opp_macro3.mp4). No blind taps:
 * no falling ball seen, no tap. [delayMs] = extra wait after the trigger.
 */
class ParryWatch(private val delayMs: Long) {
    private var boxFrames = 0
    private var markFrames = 0      // frames in a row with the marker's brackets visible
    private var boxAt = 0L          // when this projectile was first seen (box or brackets; ns), 0 = none
    private var lastSeenNs = 0L     // last frame the box or the brackets were seen
    private var markSeenNs = 0L     // last frame the brackets were seen (this projectile)
    private var markMissing = 0     // frames in a row without them since
    private var tapped = false
    private var minW = 0f           // narrowest the brackets have been (0 = not seen)
    private var shrinkSteps = 0     // frames they got narrower than ever
    private var stillFrames = 0     // frames in a row since then (pixel jitter doesn't count as change)
    private var dueAt = 0L          // tap at this time (ns), 0 = not yet
    private val ball = BallWatch()
    /** The falling ball's lowest edge (for the log), or NaN. */
    val ballBottom get() = ball.bottom

    /** Where the bar should go (screen fraction), or null = follow the fish as usual. */
    var target: Float? = null; private set
    /** Marker width (fraction of screen width), for the log. */
    var markerW = 0f; private set
    val active get() = boxAt != 0L
    // Pressing the bar is fine during the ball's flight, but not INSIDE the TAP HERE box: the macro used to press at
    // (0.5, 0.5), inside it, so every steering press was an early box tap = MISS (live 2026-12-05). Oppressor presses
    // just below the box at (0.5, 0.62) instead ((0.78, 0.88) didn't move the bar at all); the one box tap comes when the brackets close, in the slow window that
    // opens when the ball reaches the bar (user).

    /** Feed every frame. Returns true once per projectile: tap the box now. */
    fun update(f: Pixels, nowNs: Long): Boolean {
        val box = boxShowing(f)
        val mark = marker(f)
        if (box) boxFrames++ else boxFrames = 0
        if (mark != null) markFrames++ else markFrames = 0
        if (box || mark != null) lastSeenNs = nowNs
        // Starts with the box (2 frames) or the brackets (2 frames): live, the brackets came ~0.1 s before the box.
        if (boxAt == 0L && (boxFrames >= 2 || markFrames >= 2)) {
            boxAt = nowNs; tapped = false; minW = 0f; shrinkSteps = 0; stillFrames = 0; dueAt = 0L; markSeenNs = 0L; markMissing = 0
            ball.reset()
        }
        if (boxAt == 0L) return false
        if (mark != null) {
            val (x, w) = mark
            target = x; markerW = w; markSeenNs = nowNs; markMissing = 0
            if (minW == 0f || w < minW - SHRINK_EPS) { if (minW != 0f) shrinkSteps++; minW = w; stillFrames = 0 }
            else stillFrames++
        } else if (markSeenNs != 0L) markMissing++
        // The tap: while the ball is falling onto the bar (BallWatch). Tapping when the brackets had closed came
        // 0.2-0.3 s before the ball even started to fall: MISS 4/4 (opp_macro3, 2026-12-07).
        if (ball.update(f, nowNs) && dueAt == 0L) dueAt = nowNs + delayMs * 1_000_000L
        // No blind taps (no "vanished" rule, no timer): any press before the slow window is a MISS.
        // Over: nothing seen for a while (by time: at ~60 fps a frame count was only ~0.1 s, and the box edge
        // flickers - live 2026-12-05), or long past the impact.
        if (nowNs - lastSeenNs > GONE_MS * 1_000_000L || nowNs - boxAt > MAX_NS) { boxAt = 0L; target = null; markerW = 0f; return false }
        if (!tapped && dueAt != 0L && nowNs >= dueAt) { tapped = true; return true }
        return false
    }

    /** The TAP HERE box's top edge: a thin row brighter than 4 px above and below, across most of the box. */
    fun boxShowing(f: Pixels): Boolean {
        val s = f.h / 1080f
        val x0 = (BOX_X0 * f.w).toInt(); val x1 = (BOX_X1 * f.w).toInt(); val step = maxOf(1, (6 * s).toInt())
        val d = maxOf(2, (4 * s).toInt())
        var y = (EDGE_Y0 * f.h).toInt()
        val yEnd = (EDGE_Y1 * f.h).toInt()
        while (y <= yEnd) {
            var n = 0; var hit = 0; var x = x0
            while (x <= x1) {
                val g = gray(f.pixel(x, y))
                if (g - gray(f.pixel(x, y - d)) > EDGE_STEP && g - gray(f.pixel(x, y + d)) > EDGE_STEP) hit++
                n++; x += step
            }
            if (n > 0 && hit * 2 >= n) return true
            y++
        }
        return false
    }

    /**
     * The marker on the track, from its brackets' corner arms: short horizontal near-white strokes (10 px up to
     * MAX_ARM of the width). The dagger's white highlight is a thin vertical streak, so it has no such strokes
     * (it was read as "the marker" at 0.545 all through a live run). The group of arms with the most strokes
     * gives the bracket's outer edges. (centre, width) or null.
     */
    fun marker(f: Pixels): Pair<Float, Float>? {
        val x0 = (TRACK_X0 * f.w).toInt(); val x1 = (TRACK_X1 * f.w).toInt()
        val y0 = (BAND_Y0 * f.h).toInt(); val y1 = (BAND_Y1 * f.h).toInt()
        val minArm = maxOf(3, (10 * f.w / 2424f).toInt()); val maxArm = (MAX_ARM * f.w).toInt()
        val arms = ArrayList<IntArray>()
        var y = y0
        while (y <= y1) {
            var a = -1
            for (x in x0..x1 + 1) {
                val white = x <= x1 && lum(f.pixel(x, y)) >= WHITE
                if (white && a < 0) a = x
                if (!white && a >= 0) { if (x - a in minArm..maxArm) arms += intArrayOf(a, x - 1); a = -1 }
            }
            y += 2
        }
        if (arms.size < 2) return null
        arms.sortBy { it[0] }
        val join = (MAX_MARKER_W * f.w).toInt()
        var bestA = 0; var bestB = 0; var bestN = 0
        var i = 0
        while (i < arms.size) {
            var j = i; var end = arms[i][1]
            while (j + 1 < arms.size && arms[j + 1][0] - arms[i][0] <= join) { j++; end = maxOf(end, arms[j][1]) }
            if (j - i + 1 > bestN) { bestN = j - i + 1; bestA = arms[i][0]; bestB = end }
            i = j + 1
        }
        if (bestN < 2) return null
        val w = (bestB - bestA).toFloat() / f.w
        if (w < MIN_MARKER_W) return null          // something small and white near the bar, not the brackets
        if (w > MAX_MARKER_W) return null          // a white flash, not the marker
        return ((bestA + bestB) / 2f / f.w) to w
    }

    private fun lum(c: Int) = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
    private fun gray(c: Int) = lum(c) / 3

    companion object {
        const val BOX_X0 = 0.33f; const val BOX_X1 = 0.67f       // across the box (inside its ends)
        const val EDGE_Y0 = 0.205f; const val EDGE_Y1 = 0.245f   // where its top edge sits (~0.224)
        const val EDGE_STEP = 20
        const val TRACK_X0 = 0.31f; const val TRACK_X1 = 0.69f
        const val BAND_Y0 = 0.79f; const val BAND_Y1 = 0.89f     // the track band, below "Tap & Hold Anywhere!"
        const val WHITE = 690                                     // R+G+B; frets ~473, the dagger ~611
        const val MAX_MARKER_W = 0.10f                            // brackets start ~0.07 wide
        const val CLOSE_W = 0.0325f                               // brackets snug on the ◇ (floor 0.028-0.032)
        const val STILL_MAX_W = 0.040f                            // "stopped shrinking" only counts this narrow
        const val SHRINK_EPS = 0.0008f                            // ~2 px: smaller changes are jitter
        const val FALLBACK_MS = 1100L                             // box seen -> impact was 1.15-1.45 s
        const val GONE_MS = 400L                                  // box not seen this long = over
        const val MAX_ARM = 0.03f                                 // longest bracket arm (fraction of width)
        const val MIN_MARKER_W = 0.02f                            // brackets are >= 0.028 wide; a 0.004 "marker" fired at every reel start
        const val MAX_NS = 3_000_000_000L
        const val TAP_X = 0.5f; const val TAP_Y = 0.37f           // inside the box ("TAP HERE" text)
        const val TAP_MS = 100L                                   // the user's taps: 85-115 ms
        const val GAP_MS = 600L                                   // the bar goes dark around a projectile: tracker coasts this long
    }
}

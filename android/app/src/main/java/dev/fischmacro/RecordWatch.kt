package dev.fischmacro

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Record Breaker's check (wiki + hand-played tune/record_breaker/rb_hand_rec.mp4, 2026-12-07).
 * 1.5 s into the reel and every 10 s after, a black record shows at (0.5, 0.407) with a pink arc (~64°) on its rim
 * and a short yellow part (~14°) in its middle; a white marker runs round the rim clockwise at ~360°/s, starting at
 * ~310°. Pressing the Special Action (on mobile: tapping the record) with the marker on the arc = Hit (+10%, yellow =
 * Crit +15%); no press within 2.5 s or outside the arc = miss (-9% progress, -27% bar speed). The arc moves every check.
 *
 * Per frame: 180 points on the arc ring tell pink / yellow / white (marker); the record counts as showing with >= 10
 * pink points and a dark inside. Target = the yellow's centre. The marker's speed is a line fit over its last 5
 * angles; tap when it will reach the target in [leadMs] (tap + game delay), but only on a clean approach (seen
 * before that point), else wait a lap. After [LATE_MS] a landing anywhere in the pink is taken, after [LAST_MS]
 * the next one in the pink: a Hit beats an automatic miss.
 * Replayed on the video (4 checks): no false records; with lead 120 ms all 4 taps land within 2° of the yellow centre.
 */
class RecordWatch(private val leadMs: Long) {
    private var onSince = 0L            // ns the record appeared, 0 = not showing
    private var goneFrames = 0
    private var tapped = false
    private var target = Float.NaN      // degrees, clockwise from 3 o'clock (screen y down)
    private var pinkFrom = 0f; private var pinkTo = 0f
    private val ts = LongArray(5); private val angs = FloatArray(5); private var n = 0
    private var prevDue = Float.NaN

    val showing get() = onSince != 0L

    /** Feed every frame. True = tap the record now. */
    fun update(f: Pixels, nowNs: Long): Boolean {
        val s = sample(f)
        if (s == null) {
            if (onSince != 0L && ++goneFrames >= GONE_FRAMES) reset()
            return false
        }
        goneFrames = 0
        if (onSince == 0L) onSince = nowNs
        if (!s.yellow.isNaN()) target = s.yellow else if (target.isNaN()) target = s.pinkMid
        pinkFrom = s.pinkFrom; pinkTo = s.pinkTo
        if (tapped || s.marker.isNaN()) return false
        // marker history (only once the record has finished growing in)
        val age = (nowNs - onSince) / 1_000_000L
        if (age < WARMUP_MS) return false
        if (n == ts.size) { System.arraycopy(ts, 1, ts, 0, n - 1); System.arraycopy(angs, 1, angs, 0, n - 1); n-- }
        ts[n] = nowNs; angs[n] = s.marker; n++
        if (n < ts.size) return false
        val speed = speed() ?: return false
        val a = s.marker
        val d = ((target - a) % 360f + 360f) % 360f
        val due = d / speed * 1000f - leadMs                  // ms until the tap should go
        val clean = !prevDue.isNaN() && prevDue > 0f && d <= 330f
        prevDue = due
        val frameMs = ((ts[n - 1] - ts[n - 2]) / 1_000_000f).coerceIn(5f, 60f)
        // on time for the yellow (Crit); "clean" only matters for the frame that would be just a bit late
        var go = d <= 330f && due <= frameMs / 2 && (due >= -frameMs / 2 || (clean && due >= -CRIT_LATE_MS))
        if (!go && age >= LATE_MS) {
            // late in the check: just missed the yellow but still landing in the pink = take the Hit
            val land = (a + speed * leadMs / 1000f) % 360f
            go = inArc(land, pinkFrom, pinkTo) && (due < 0f || age >= LAST_MS)
        }
        if (go) { tapped = true; return true }
        return false
    }

    private fun inArc(x: Float, from: Float, to: Float): Boolean {
        val len = ((to - from) % 360f + 360f) % 360f
        return ((x - from) % 360f + 360f) % 360f <= len
    }

    /** Degrees per second from a line fit over the last angles (unwrapped), or null if not a steady clockwise spin. */
    private fun speed(): Float? {
        val un = FloatArray(n); un[0] = angs[0]
        for (i in 1 until n) { var dd = angs[i] - angs[i - 1]; while (dd < -180f) dd += 360f; while (dd > 180f) dd -= 360f; un[i] = un[i - 1] + dd }
        val t0 = ts[0]; var st = 0.0; var sa = 0.0; var stt = 0.0; var sta = 0.0
        for (i in 0 until n) { val t = (ts[i] - t0) / 1e9; st += t; sa += un[i]; stt += t * t; sta += t * un[i] }
        val den = n * stt - st * st; if (den <= 0.0) return null
        val k = (n * sta - st * sa) / den; val c = (sa - k * st) / n
        for (i in 0 until n) if (abs(un[i] - (k * (ts[i] - t0) / 1e9 + c)) > MAX_RESIDUAL) return null
        return k.toFloat().takeIf { it in MIN_SPEED..MAX_SPEED }
    }

    private fun reset() { onSince = 0L; goneFrames = 0; tapped = false; target = Float.NaN; n = 0; prevDue = Float.NaN }

    internal class Sample(val marker: Float, val yellow: Float, val pinkMid: Float, val pinkFrom: Float, val pinkTo: Float)

    /** The ring, or null if no record is showing. */
    internal fun sample(f: Pixels): Sample? {
        val cx = CX * f.w; val cy = CY * f.h; val rr = RING * f.h; val rd = INNER * f.h
        var pinkN = 0; var darkN = 0
        val pink = BooleanArray(STEPS); val yel = BooleanArray(STEPS); val wht = BooleanArray(STEPS)
        for (i in 0 until STEPS) {
            val a = i * 2.0 * PI / STEPS
            val c = f.pixel((cx + rr * cos(a)).toInt().coerceIn(0, f.w - 1), (cy + rr * sin(a)).toInt().coerceIn(0, f.h - 1))
            val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
            if (r >= 190 && g <= 120 && b >= 110) { pink[i] = true; pinkN++ }
            else if (r >= 200 && g >= 170 && b <= 140) yel[i] = true
            else if (r >= 200 && g >= 200 && b >= 200) wht[i] = true
            val d = f.pixel((cx + rd * cos(a)).toInt().coerceIn(0, f.w - 1), (cy + rd * sin(a)).toInt().coerceIn(0, f.h - 1))
            if ((d shr 16 and 0xFF) + (d shr 8 and 0xFF) + (d and 0xFF) <= 200) darkN++
        }
        if (pinkN < MIN_PINK || darkN * 2 < STEPS) return null
        val whtN = wht.count { it }
        // the arc as one run: pink + yellow, starting after its biggest gap
        val arc = BooleanArray(STEPS) { pink[it] || yel[it] }
        var start = 0; var bestGap = -1; var i = 0
        while (i < STEPS) { if (!arc[i]) { var j = i; while (j < i + STEPS && !arc[j % STEPS]) j++; if (j - i > bestGap) { bestGap = j - i; start = j % STEPS }; i = j } else i++ }
        val end = (start + STEPS - bestGap - 1) % STEPS
        val step = 360f / STEPS
        return Sample(
            marker = if (whtN in 1..MAX_MARKER) circMean(wht) else Float.NaN,
            yellow = if (yel.count { it } >= 2) circMean(yel) else Float.NaN,
            pinkMid = circMean(arc), pinkFrom = start * step, pinkTo = end * step)
    }

    private fun circMean(m: BooleanArray): Float {
        var sx = 0.0; var sy = 0.0
        for (i in m.indices) if (m[i]) { val a = i * 2.0 * PI / STEPS; sx += cos(a); sy += sin(a) }
        return ((Math.toDegrees(atan2(sy, sx)) + 360.0) % 360.0).toFloat()
    }

    companion object {
        const val CX = 0.5f; const val CY = 0.4074f   // record centre (screenshot 2026-12-07: radius 0.160 h)
        const val RING = 0.1445f                     // the arc/marker ring (0.137-0.152 h)
        const val INNER = 0.09f                      // dark record surface
        const val STEPS = 180
        const val MIN_PINK = 10                      // video: 10-24 on a check, 0 otherwise
        const val MAX_MARKER = 8
        const val GONE_FRAMES = 6
        const val WARMUP_MS = 200L                   // the record grows in at first: angles are off
        const val CRIT_LATE_MS = 25f
        const val LATE_MS = 1200L
        const val LAST_MS = 1600L
        const val MIN_SPEED = 120f; const val MAX_SPEED = 1500f; const val MAX_RESIDUAL = 8.0
        // where to tap: on the record, where the user tapped (0.535, 0.44-0.54)
        const val TAP_X = 0.53f; const val TAP_Y = 0.47f; const val TAP_MS = 60L
    }
}

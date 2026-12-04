package dev.fischmacro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Two independent held fingers (e.g. two reel bars, one per half of the screen) WITHOUT the
 * stuck-touch bug. Measured in the gesture lab (GestureLab.kt, tune/lab/, 2026-12-02):
 *
 *  - Replacing/cancelling a gesture while 2+ of its fingers are down leaves those fingers stuck
 *    system-wide (every later accessibility touch is swallowed). Cancelling a ONE-finger gesture
 *    is clean.
 *  - Continued strokes (willContinue) let one finger lift while the other keeps holding: give the
 *    lifting finger a final segment that ends. A continuation can't ADD a finger, though.
 *
 * So: lifting = continuation that ends that finger; pressing = a fresh gesture, which is only ever
 * sent while at most one finger is down. One gesture in flight at a time; held fingers are
 * re-extended every [KEEPALIVE_MS] so a long hold never runs out.
 *
 * [set] can be called from any thread, as often as you like.
 */
class TwoFingerHold(private val svc: AccessibilityService, private val left: Pair<Float, Float>,
                    private val right: Pair<Float, Float>) {
    private val main = Handler(Looper.getMainLooper())
    private var wantL = false; private var wantR = false
    private var strokeL: GestureDescription.StrokeDescription? = null   // non-null = that finger is down
    private var strokeR: GestureDescription.StrokeDescription? = null
    private var busy = false
    private var segmentStart = 0L
    private var closed = false

    private fun at(p: Pair<Float, Float>) = Screen.landscapeSize(svc).let { (w, h) -> Path().apply { moveTo(p.first * w, p.second * h) } }

    /** The fingers you want down now. */
    fun set(l: Boolean, r: Boolean) = main.post { if (!closed) { wantL = l; wantR = r; apply() } }

    /** Lift everything and stop (call when the minigame ends). */
    fun release() = main.post { wantL = false; wantR = false; closed = true; apply() }

    /** True when no finger is down and no gesture is in flight (updated on the main thread). */
    @Volatile private var allUp = true

    /**
     * Lifts everything and WAITS until both fingers are really up (call off the main thread). Any other
     * gesture sent before that could replace one with 2 fingers down: the stuck-touch cause.
     * Returns false on timeout.
     */
    fun releaseAndWait(timeoutMs: Long): Boolean {
        release()
        val end = SystemClock.uptimeMillis() + timeoutMs
        Thread.sleep(20)                                    // let the posted release run first
        while (!allUp && SystemClock.uptimeMillis() < end) Thread.sleep(10)
        return allUp
    }

    private fun updateAllUp() { allUp = strokeL == null && strokeR == null && !busy }

    private fun apply() {
        if (busy) return                                    // applied again when the gesture in flight finishes
        val downL = strokeL != null; val downR = strokeR != null
        val keepalive = (downL || downR) && SystemClock.uptimeMillis() - segmentStart > KEEPALIVE_MS
        if (wantL == downL && wantR == downR && !keepalive) return
        val needPress = (wantL && !downL) || (wantR && !downR)
        val b = GestureDescription.Builder()
        if (needPress) {
            // Fresh gesture with every finger wanted. Safe because at most one finger can be down here:
            // needPress means some wanted finger is up. (No check(): a throw here would crash the service.)
            strokeL = if (wantL) GestureDescription.StrokeDescription(at(left), 0, SEGMENT_MS, true) else null
            strokeR = if (wantR) GestureDescription.StrokeDescription(at(right), 0, SEGMENT_MS, true) else null
            strokeL?.let { b.addStroke(it) }; strokeR?.let { b.addStroke(it) }
        } else {
            // Continue every finger that's down: keep it (long segment) or lift it (short ending segment).
            fun next(s: GestureDescription.StrokeDescription?, want: Boolean, p: Pair<Float, Float>) =
                s?.continueStroke(at(p), 0, if (want) SEGMENT_MS else LIFT_MS, want)
            val nl = next(strokeL, wantL, left); val nr = next(strokeR, wantR, right)
            nl?.let { b.addStroke(it) }; nr?.let { b.addStroke(it) }
            strokeL = if (wantL) nl else null; strokeR = if (wantR) nr else null
        }
        segmentStart = SystemClock.uptimeMillis()
        busy = true
        val ok = svc.dispatchGesture(b.build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { busy = false; apply(); updateAllUp() }
            override fun onCancelled(g: GestureDescription?) {
                // Shouldn't happen with these rules; if it does, assume all fingers are up.
                busy = false; strokeL = null; strokeR = null; apply(); updateAllUp()
            }
        }, main)
        if (!ok) { busy = false; strokeL = null; strokeR = null }
        updateAllUp()
    }

    companion object {
        const val SEGMENT_MS = 4000L     // a held finger's segment...
        const val KEEPALIVE_MS = 2000L   // ...re-extended well before it runs out
        const val LIFT_MS = 10L          // the final segment of a lifting finger
    }
}

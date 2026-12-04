package dev.fischmacro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.TextView

/**
 * Debug-only "gesture lab" for the stuck-touch investigation (2026-12-02).
 *
 * A full-screen page that logs every touch event it receives (tag FischLab), and runs one gesture
 * pattern through the accessibility service on request. The patterns deliberately OVERLAP gestures
 * (the macro itself never does since the 2026-12-01 stuck-pointer incident) to find out which
 * patterns leave "fingers" stuck. Check with `adb shell dumpsys input` (TouchStatesByDisplay) after each.
 *
 *   adb shell am start -n dev.fischmacro/.GestureLabActivity --es exp P3
 *
 * Does nothing in non-debuggable builds.
 */
class GestureLabActivity : Activity() {
    private val down = sortedSetOf<Int>()
    private lateinit var label: TextView

    private fun debuggable() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!debuggable()) { finish(); return }
        label = TextView(this).apply {
            setBackgroundColor(Color.rgb(20, 22, 26)); setTextColor(Color.WHITE); textSize = 18f
            setPadding(60, 60, 60, 60); text = "Gesture lab"
        }
        setContentView(label)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        run(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); run(intent) }

    private fun run(i: Intent?) {
        val exp = i?.getStringExtra("exp") ?: return
        down.clear()
        Log.d(TAG, "=== $exp start")
        Handler(Looper.getMainLooper()).postDelayed({
            val svc = TapService.instance
            if (svc == null) { Log.d(TAG, "no accessibility service"); return@postDelayed }
            Thread { Lab.run(svc, exp); Thread.sleep(1500)
                runOnUiThread { Log.d(TAG, "=== $exp done; pointers the page still thinks are down: $down"); label.text = "$exp done, down=$down" }
            }.start()
        }, 600)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val id = e.getPointerId(e.actionIndex)
        val name = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down += id; "DOWN" }
            MotionEvent.ACTION_POINTER_DOWN -> { down += id; "PTR_DOWN" }
            MotionEvent.ACTION_UP -> { down -= id; "UP" }
            MotionEvent.ACTION_POINTER_UP -> { down -= id; "PTR_UP" }
            MotionEvent.ACTION_CANCEL -> { down.clear(); "CANCEL" }
            MotionEvent.ACTION_MOVE -> return true      // too chatty
            else -> "act${e.actionMasked}"
        }
        val ids = (0 until e.pointerCount).map { e.getPointerId(it) }
        Log.d(TAG, "$name id=$id count=${e.pointerCount} ids=$ids dev=${e.deviceId} x=${e.getX(e.actionIndex).toInt()}")
        label.text = "down=$down"
        return true
    }

    companion object { const val TAG = "FischLab" }
}

/** The patterns. Each dispatches straight through the service (no waiting between gestures). */
object Lab {
    private fun stroke(svc: AccessibilityService, xf: Float, yf: Float, ms: Long, cont: Boolean = false) =
        Screen.landscapeSize(svc).let { (w, h) ->
            GestureDescription.StrokeDescription(Path().apply { moveTo(xf * w, yf * h) }, 0, ms, cont)
        }

    private fun send(svc: AccessibilityService, tag: String, vararg s: GestureDescription.StrokeDescription) {
        val b = GestureDescription.Builder(); s.forEach { b.addStroke(it) }
        Handler(Looper.getMainLooper()).post {
            svc.dispatchGesture(b.build(), object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { Log.d(GestureLabActivity.TAG, "  $tag completed") }
                override fun onCancelled(g: GestureDescription?) { Log.d(GestureLabActivity.TAG, "  $tag CANCELLED") }
            }, null)
        }
    }

    fun run(svc: AccessibilityService, exp: String) {
        val L = 0.3f; val R = 0.7f; val Y = 0.5f
        when (exp) {
            // P1: one short tap (control).
            "P1" -> send(svc, "tap", stroke(svc, 0.5f, Y, 50))
            // P2: one-finger hold, cut short by a one-finger tap (what the reel does all the time).
            "P2" -> { send(svc, "hold1", stroke(svc, L, Y, 2000)); Thread.sleep(400); send(svc, "tap1", stroke(svc, R, Y, 50)) }
            // P3: TWO-finger hold, cut short by a one-finger tap (suspected trigger).
            "P3" -> { send(svc, "hold2", stroke(svc, L, Y, 2000), stroke(svc, R, Y, 2000)); Thread.sleep(400); send(svc, "tap1", stroke(svc, 0.5f, Y, 50)) }
            // P4: three-finger 30 ms taps sent every 10 ms (overlapping, like old rhythm chords).
            "P4" -> repeat(10) { send(svc, "tap3#$it", stroke(svc, 0.25f, Y, 30), stroke(svc, 0.5f, Y, 30), stroke(svc, 0.75f, Y, 30)); Thread.sleep(10) }
            // P5: reel-style pulses: one-finger long hold, cancelled by a 1 ms tap, 20 times.
            "P5" -> repeat(20) { send(svc, "hold#$it", stroke(svc, L, Y, 60_000)); Thread.sleep(35); send(svc, "rel#$it", stroke(svc, L, Y, 1)); Thread.sleep(35) }
            // P6: two-finger hold where one finger toggles (naive two-bar control), 20 times.
            "P6" -> { repeat(20) {
                if (it % 2 == 0) send(svc, "LR#$it", stroke(svc, L, Y, 60_000), stroke(svc, R, Y, 60_000))
                else send(svc, "L#$it", stroke(svc, L, Y, 60_000))
                Thread.sleep(70) }
                send(svc, "end", stroke(svc, 0.5f, 0.9f, 1)) }
            // P7: continued strokes (willContinue): two fingers held, then right finger lifts, left continues.
            "P7" -> {
                val l1 = stroke(svc, L, Y, 300, cont = true); val r1 = stroke(svc, R, Y, 300, cont = true)
                send(svc, "LR(cont)", l1, r1); Thread.sleep(250)
                val (w, h) = Screen.landscapeSize(svc)
                val l2 = l1.continueStroke(Path().apply { moveTo(L * w, Y * h) }, 0, 300, true)
                send(svc, "L(cont)", l2); Thread.sleep(250)
                val l3 = l2.continueStroke(Path().apply { moveTo(L * w, Y * h) }, 0, 50, false)
                send(svc, "L(end)", l3)
            }
            // P8: THREE-finger hold cut short by a one-finger tap (the 12-01 incident had 3 stuck).
            "P8" -> { send(svc, "hold3", stroke(svc, 0.25f, Y, 2000), stroke(svc, 0.5f, Y, 2000), stroke(svc, 0.75f, Y, 2000)); Thread.sleep(400); send(svc, "tap1", stroke(svc, 0.5f, 0.8f, 50)) }
            // R4: a three-finger tap that completes normally.
            "R4" -> send(svc, "tap3", stroke(svc, 0.25f, Y, 50), stroke(svc, 0.5f, Y, 50), stroke(svc, 0.75f, Y, 50))
            // P9: continued strokes done properly. Each gesture continues every still-held finger; a
            // finger lifts by giving it a final segment that ENDS (willContinue=false); a finger goes
            // back down as a NEW stroke inside the next continuation gesture.
            "P9" -> {
                val (w, h) = Screen.landscapeSize(svc)
                fun at(x: Float) = Path().apply { moveTo(x * w, Y * h) }
                val l1 = GestureDescription.StrokeDescription(at(L), 0, 250, true)
                val r1 = GestureDescription.StrokeDescription(at(R), 0, 250, true)
                send(svc, "g1 L+R down", l1, r1); Thread.sleep(180)
                val l2 = l1.continueStroke(at(L), 0, 250, true)
                val r2 = r1.continueStroke(at(R), 0, 30, false)          // right finger lifts
                send(svc, "g2 L holds, R lifts", l2, r2); Thread.sleep(180)
                val l3 = l2.continueStroke(at(L), 0, 250, true)
                val r3 = GestureDescription.StrokeDescription(at(R), 0, 250, true)   // right finger down again
                send(svc, "g3 L holds, R down", l3, r3); Thread.sleep(180)
                val l4 = l3.continueStroke(at(L), 0, 40, false)
                val r4 = r3.continueStroke(at(R), 0, 40, false)
                send(svc, "g4 both lift", l4, r4)
            }
            // P10: two-finger control that never cancels with 2+ fingers down:
            //  lift = end that finger's stroke inside a continuation; press = fresh gesture, only sent
            //  while at most ONE finger is down (a one-finger cancel is clean). Long 5 s segments.
            "P10" -> {
                val (w, h) = Screen.landscapeSize(svc)
                fun at(x: Float) = Path().apply { moveTo(x * w, Y * h) }
                fun s(x: Float, ms: Long, cont: Boolean) = GestureDescription.StrokeDescription(at(x), 0, ms, cont)
                var l = s(L, 5000, true); var r = s(R, 5000, true)
                send(svc, "both down", l, r); Thread.sleep(300)
                l = l.continueStroke(at(L), 0, 5000, true); val rEnd = r.continueStroke(at(R), 0, 30, false)
                send(svc, "R up (L holds)", l, rEnd); Thread.sleep(300)
                l = s(L, 5000, true); r = s(R, 5000, true)
                send(svc, "both down (fresh, 1 finger was down)", l, r); Thread.sleep(300)
                val lEnd = l.continueStroke(at(L), 0, 30, false); r = r.continueStroke(at(R), 0, 5000, true)
                send(svc, "L up (R holds)", lEnd, r); Thread.sleep(300)
                l = s(L, 5000, true); r = s(R, 5000, true)
                send(svc, "both down again (fresh)", l, r); Thread.sleep(1200)    // > 1 s into a 5 s segment
                send(svc, "both up", l.continueStroke(at(L), 0, 30, false), r.continueStroke(at(R), 0, 30, false))
            }
            // P11: stress test of the real TwoFingerHold: random finger changes every 30-90 ms for 8 s.
            "P11" -> {
                val h2 = TwoFingerHold(svc, L to Y, R to Y)
                val rnd = java.util.Random(11)
                val end = android.os.SystemClock.uptimeMillis() + 8000
                var n = 0
                while (android.os.SystemClock.uptimeMillis() < end) {
                    h2.set(rnd.nextBoolean(), rnd.nextBoolean()); n++
                    Thread.sleep(30L + rnd.nextInt(60))
                }
                h2.release()
                Log.d(GestureLabActivity.TAG, "  P11: $n random changes requested")
            }
            // S1: the macro's self-test (does a tap on the status strip arrive?).
            "S1" -> Log.d(GestureLabActivity.TAG, "  touchWorks = ${(svc as TapService).touchWorks()}")
            // S2: the macro's repair, then the self-test.
            "S2" -> { val ok = (svc as TapService).repairStuckTouches(); Log.d(GestureLabActivity.TAG, "  repair = $ok, touchWorks = ${svc.touchWorks()}") }
            // ---- recovery attempts (run while pointers are stuck)
            // R1: a plain two-finger tap that completes normally.
            "R1" -> send(svc, "tap2", stroke(svc, L, Y, 50), stroke(svc, R, Y, 50))
            // R2: nudge the accessibility input filter: briefly request key-event filtering, then drop it.
            "R2" -> {
                val info = svc.serviceInfo
                val before = info.flags
                info.flags = before or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                Handler(Looper.getMainLooper()).post { svc.serviceInfo = info }
                Thread.sleep(400)
                info.flags = before
                Handler(Looper.getMainLooper()).post { svc.serviceInfo = info }
                Log.d(GestureLabActivity.TAG, "  input filter nudged")
            }
            // R3: a two-finger long press (1 s) that completes normally.
            "R3" -> send(svc, "hold2-complete", stroke(svc, L, Y, 1000), stroke(svc, R, Y, 1000))
            else -> Log.d(GestureLabActivity.TAG, "unknown pattern $exp")
        }
    }
}

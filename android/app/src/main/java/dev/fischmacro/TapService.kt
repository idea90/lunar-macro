package dev.fischmacro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT as WRAP
import kotlin.math.abs

/**
 * Accessibility service that
 *  - performs taps/holds for the macro, and
 *  - shows the floating overlay bar (▶ start/pause, hold = stop; ⚙ settings, hold = hide; drag = move).
 * Must be enabled in Settings > Accessibility.
 */
class TapService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var overlay: LinearLayout? = null
    private lateinit var button: TextView
    private lateinit var statusText: TextView
    private lateinit var profileText: TextView
    private lateinit var statusDot: View

    override fun onServiceConnected() {
        instance = this
        if (!overlayHidden(this)) showOverlay()
        addTouchProbe()
    }

    // ------------------------------------------------------------------ hide / show the floating buttons

    val overlayShowing get() = overlay != null

    /** Where the floating bar is on screen (px), so the macro never mistakes its own ▶/⚙ for SHAKE. */
    @Volatile var overlayBounds: android.graphics.Rect? = null
        private set
    /** Where the top status strip is (px) - also ignored when looking for SHAKE. */
    @Volatile var stripBounds: android.graphics.Rect? = null
        private set
    private lateinit var stripText: TextView

    private fun updateStripBounds() {
        val v = stripView ?: run { stripBounds = null; return }
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        stripBounds = android.graphics.Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    private fun updateOverlayBounds() {
        val v = overlay ?: run { overlayBounds = null; return }
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        overlayBounds = android.graphics.Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    /** Show or hide the ▶ pill and ⚙ button. Remembered across restarts. */
    fun setOverlayVisible(visible: Boolean) = main.post {
        setOverlayHidden(this, !visible)
        if (visible) {
            if (overlay == null) showOverlay()
        } else {
            closeSettingsPanel()
            closeRodPanel()
            val wm = getSystemService(WindowManager::class.java)
            listOfNotNull(overlay, stripView).forEach { runCatching { wm.removeView(it) } }
            overlay = null; stripView = null; overlayBounds = null; stripBounds = null
            android.widget.Toast.makeText(this,
                "Floating buttons hidden. Open the Lunar Macro app to show them again.",
                android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        instance = null
        val wm = getSystemService(WindowManager::class.java)
        listOfNotNull(overlay, stripView, panel, probe).forEach { runCatching { wm.removeView(it) } }
        overlay = null; stripView = null; panel = null; probe = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    // ------------------------------------------------------------------ gestures

    /** Press at (xFrac, yFrac) of the landscape screen for [ms] milliseconds. */
    /**
     * When the last short gesture (tap/hold/multi-tap) ends (uptime ms). Starting a new gesture while
     * one is still running makes Android cancel it - and a cancelled multi-finger gesture can leave
     * "fingers" stuck down system-wide (touch then breaks until a phone restart). So wait instead.
     */
    @Volatile private var busyUntil = 0L

    // ------------------------------------------------------------------ stuck-touch check & repair
    // Gesture lab (tune/lab/README.md): cancelling a gesture while 2+ of its fingers are down leaves
    // them stuck system-wide and every later injected touch is swallowed. A normal tap with at least
    // as many fingers clears it (and isn't delivered anywhere).

    /** A tiny invisible touchable window in the top-left corner, always there (also when the overlay
     * is hidden), so the macro can check that its taps still arrive. */
    private var probe: View? = null
    @Volatile private var probeDownAt = 0L
    @Volatile private var probeCentre: Pair<Float, Float>? = null

    @SuppressLint("ClickableViewAccessibility")
    private fun addTouchProbe() {
        if (probe != null) return
        val wm = getSystemService(WindowManager::class.java)
        val size = (8 * resources.displayMetrics.density).toInt().coerceAtLeast(6)
        val v = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) probeDownAt = android.os.SystemClock.uptimeMillis(); true }
        }
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = 0; y = 0
            if (android.os.Build.VERSION.SDK_INT >= 30)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        runCatching { wm.addView(v, lp); probe = v }
        v.viewTreeObserver.addOnGlobalLayoutListener {
            val loc = IntArray(2); v.getLocationOnScreen(loc)
            probeCentre = (loc[0] + v.width / 2f) to (loc[1] + v.height / 2f)
        }
    }

    private fun tapProbe(fingers: Int, ms: Long) {
        val (x, y) = probeCentre ?: return
        val b = GestureDescription.Builder()
        // All fingers within a few px of the probe (top-left corner: nothing of the game's there).
        for (i in 0 until fingers) b.addStroke(GestureDescription.StrokeDescription(
            Path().apply { moveTo(x + (i % 3) * 3f, y + (i / 3) * 3f) }, 0, ms))
        dispatchShort(b.build(), ms)
    }

    /** Does an injected tap still arrive? Null if the probe isn't ready. Call off the main thread. */
    fun touchWorks(): Boolean? {
        probeCentre ?: return null
        val t0 = android.os.SystemClock.uptimeMillis()
        tapProbe(1, 40)
        Thread.sleep(Config.TOUCH_CHECK_MS)
        return probeDownAt >= t0
    }

    /**
     * Clears stuck fingers without a phone restart: a normal tap with as many fingers as are stuck
     * lifts them. We can't see how many, so escalate 2, 3, 4, 5 fingers, checking after each. Never
     * jump high: with 2 stuck, a 10-finger tap went over Android's limit, got cancelled itself and
     * left 11 stuck (gesture lab, 2026-12-02). A tap with fewer fingers than are stuck changes nothing.
     */
    fun repairStuckTouches(): Boolean {
        for (k in 2..Config.REPAIR_MAX_FINGERS) {
            tapProbe(k, 50)
            Thread.sleep(150)
            if (touchWorks() == true) { Log.d("FischMacro", "touch repaired with a $k-finger tap"); return true }
        }
        return false
    }

    /** A short gesture is still in progress (the next one would wait for it). Read-only, for callers
     * that would rather keep working than block - e.g. rhythm, which batches lanes meanwhile. */
    val gestureBusy: Boolean get() = busyUntil > android.os.SystemClock.uptimeMillis()

    private fun waitForPreviousGesture() {
        val wait = busyUntil - android.os.SystemClock.uptimeMillis()
        if (wait > 0 && Looper.myLooper() != Looper.getMainLooper()) Thread.sleep(minOf(wait, 2000L))
    }

    private fun dispatchShort(g: GestureDescription, ms: Long) {
        waitForPreviousGesture()
        busyUntil = android.os.SystemClock.uptimeMillis() + ms + 60
        main.post {
            dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { busyUntil = 0L }
                override fun onCancelled(d: GestureDescription?) { busyUntil = 0L }
            }, main)
        }
    }

    fun hold(xFrac: Float, yFrac: Float, ms: Long) {
        val (w, h) = Screen.landscapeSize(this)
        val path = Path().apply { moveTo(xFrac * w, yFrac * h) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceAtLeast(1)))
            .build()
        dispatchShort(gesture, ms.coerceAtLeast(1))
    }

    fun tap(xFrac: Float, yFrac: Float) = hold(xFrac, yFrac, 50)

    /** Tap several points at once (multi-finger), e.g. rhythm lanes. */
    fun tapMany(points: List<Pair<Float, Float>>, ms: Long) {
        if (points.isEmpty()) return
        val (w, h) = Screen.landscapeSize(this)
        val b = GestureDescription.Builder()
        for ((x, y) in points.take(GestureDescription.getMaxStrokeCount())) {
            b.addStroke(GestureDescription.StrokeDescription(
                Path().apply { moveTo(x * w, y * h) }, 0, ms))
        }
        dispatchShort(b.build(), ms)
    }

    // ------------------------------------------------------------------ continuous hold (reel)
    //
    // Holding = one long press. Letting go = dispatching a 1ms tap, which cancels the long press
    // (the system lifts that finger). Roblox didn't treat chained "willContinue" segments as a hold.

    private var holding = false

    /** Call as often as you like (any thread); only actual changes send a gesture. */
    fun setHolding(want: Boolean, xFrac: Float, yFrac: Float) {
        main.post {
            if (want == holding) return@post
            holding = want
            val (w, h) = Screen.landscapeSize(this)
            val path = Path().apply { moveTo(xFrac * w, yFrac * h) }
            val ms = if (want) 60_000L else 1L
            dispatchGesture(GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build(),
                object : GestureResultCallback() {
                    // A long press that ends on its own (60s) means we're no longer holding.
                    override fun onCompleted(g: GestureDescription?) { if (want) holding = false }
                }, main)
        }
    }

    // ------------------------------------------------------------------ overlay

    fun setStatus(text: String) = main.post {
        if (overlay == null) return@post
        statusText.text = text
        refreshButton()
    }

    fun onMacroStopped() = main.post {
        if (overlay == null) return@post
        statusText.text = "Stopped"
        refreshButton()
    }

    fun refreshOverlay() = main.post { refreshButton() }

    fun toast(msg: String) = main.post { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show() }

    private fun refreshButton() {
        if (overlay == null) return  // floating buttons hidden
        val m = MacroService.instance
        val active = m != null && !m.paused
        // Green/red on a dark bar so the overlay never looks like the white SHAKE button
        // or the reel bar to the macro's own screen reading.
        button.text = ""
        button.background = withIcon(circle(if (active) Color.rgb(226, 84, 84) else Color.rgb(74, 214, 140)),
            if (active) R.drawable.ic_pause else R.drawable.ic_play, if (active) Color.WHITE else Color.rgb(16, 40, 26), 7)
        statusDot.background = circle(when {
            m == null -> Color.rgb(120, 124, 132)
            m.paused -> Color.rgb(240, 172, 60)
            else -> Color.rgb(74, 214, 140)
        })
        // Config initials, e.g. "Stellarwave Melody" -> "SM", "Default" -> "DE".
        val name = Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG
        val words = name.split(' ', '-', '_').filter { it.isNotEmpty() }
        profileText.text = (if (words.size >= 2) words.take(2).joinToString("") { it.take(1) } else name.take(2)).uppercase()
        // Top strip: which config (rod) is in use, plus the Lullaby mode when that's the minigame.
        if (stripView != null) {
            // Use the values already loaded (the macro reloads them each round); reading the config
            // file here ran on the main thread at every SHAKE tap.
            val mode = if (Settings.minigame == "clock")
                Settings.fields.first { it.key == "lullabyMode" }.options.firstOrNull { it.first == Settings.lullabyMode }?.second
            else null
            // Second line: catches per hour and average reel time this session (SessionStats).
            stripText.text = listOfNotNull(listOfNotNull(name, mode).joinToString("  ·  "), SessionStats.short()).joinToString("\n")
        }
    }

    private fun onButtonClick() {
        val m = MacroService.instance
        if (m == null) {
            // Screen share is allowed in the app (not over the game): open it there.
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            android.widget.Toast.makeText(this, "Allow screen share here, then tap ▶ in Fisch", android.widget.Toast.LENGTH_LONG).show()
            statusText.text = "Allow in app"
        } else {
            m.paused = !m.paused
            statusText.text = if (m.paused) "Paused" else "Running"
        }
        refreshButton()
    }

    /** ✕ on the bar: end the screen share (stops the macro) and hide the overlay. */
    private fun closeAndStop() {
        if (MacroService.instance != null) onButtonLongPress()
        setOverlayVisible(false)
    }

    private fun onButtonLongPress() {
        // Fully stop: ends screen recording too.
        startService(Intent(this, MacroService::class.java).setAction(MacroService.ACTION_STOP))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlay() {
        val wm = getSystemService(WindowManager::class.java)
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()

        // One floating bar:  ( ▶ )  ● Status / config  ( ⚙ )
        // Tap ▶ = start/pause, hold ▶ = stop, tap ⚙ = settings, hold ⚙ = hide, drag anywhere = move.
        button = TextView(this).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        statusDot = View(this)
        statusText = TextView(this).apply {
            textSize = 10.5f; text = "Idle"
            setTextColor(Color.rgb(236, 237, 240))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            maxLines = 1
        }
        profileText = TextView(this).apply {
            textSize = 8.5f
            setTextColor(Color.rgb(150, 155, 163))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = px(96f)
        }
        val gear = TextView(this).apply {
            gravity = Gravity.CENTER
            background = withIcon(circle(Color.argb(40, 255, 255, 255)), R.drawable.ic_gear, Color.rgb(225, 227, 231), 6)
        }
        // Rod switch (2026-12-12, the user asked for it): pick the config for the rod in hand without
        // opening the settings panel. Same dark ring as ⚙; the SHAKE search skips the whole bar.
        val rod = TextView(this).apply {
            gravity = Gravity.CENTER
            background = withIcon(circle(Color.argb(40, 255, 255, 255)), R.drawable.ic_rod, Color.rgb(225, 227, 231), 6)
        }
        // ✕: hide the overlay and end the screen share in one tap.
        val close = TextView(this).apply {
            gravity = Gravity.CENTER
            background = withIcon(circle(Color.argb(40, 255, 255, 255)), R.drawable.ic_close, Color.rgb(225, 227, 231), 7)
        }
        // Vertical bar:  ( ▶ )  /  ( rod )  /  ( ⚙ )  /  ( ✕ ). It grew by one button for the rod switch;
        // overlayBounds follows the bar's real size, so the SHAKE skip area grows with it. The status dot was removed (2026-12-04): ▶/❚❚ shows the state.
        // statusDot / statusText / profileText are still updated but no longer shown (the app shows the status).
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(4f), px(4f), px(4f), px(4f))
            background = nightPanel(18 * dp)
            addView(button, LinearLayout.LayoutParams(px(28f), px(28f)))
            addView(rod, LinearLayout.LayoutParams(px(28f), px(28f)).apply { topMargin = px(6f) })
            addView(gear, LinearLayout.LayoutParams(px(28f), px(28f)).apply { topMargin = px(6f) })
            addView(close, LinearLayout.LayoutParams(px(28f), px(28f)).apply { topMargin = px(6f) })
        }
        // Default spot: hugging the left edge, a bit down from the top (clear of Roblox's top-left
        // buttons, and above the camera hole in landscape).
        val params = overlayParams(x = 0, y = (90 * dp).toInt()).apply {
            // Allow it into the camera-cutout strip, so it can sit right at the screen edge.
            if (android.os.Build.VERSION.SDK_INT >= 30)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (android.os.Build.VERSION.SDK_INT >= 28)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        makeDraggable(button, params, bar, onTap = ::onButtonClick, onLongPress = ::onButtonLongPress)
        makeDraggable(rod, params, bar, onTap = ::openRodPanel, onLongPress = null)
        makeDraggable(gear, params, bar, onTap = ::openSettingsPanel, onLongPress = { setOverlayVisible(false) })
        makeDraggable(close, params, bar, onTap = ::closeAndStop, onLongPress = null)
        wm.addView(bar, params)
        overlay = bar
        bar.viewTreeObserver.addOnGlobalLayoutListener { updateOverlayBounds() }

        // ---- Small status strip (the config in use). Starts at the top right, under Roblox's ⋯ button and
        // the FPS counter; drag it to move it (position is remembered). It used to be fixed top-centre, but
        // the macro reads its own screen and SHAKE buttons appear there (2026-12-02); SHAKE never shows
        // further right than ~85% across, so the default spot is clear of it.
        stripText = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.rgb(220, 223, 228))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            maxLines = 2
            maxWidth = (Screen.landscapeSize(this@TapService).first * 0.11f).toInt()   // stays clear of the play area
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(px(10f), px(3f), px(10f), px(3f))
            background = nightPanel(10 * dp)
        }
        val stripParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END   // x = distance from the right edge
            val saved = stripPos(this@TapService)
            x = saved?.first ?: px(4f)
            y = saved?.second ?: (Screen.landscapeSize(this@TapService).second * 0.16f).toInt()   // under the ⋯ button / FPS counter
            // Like the floating bar: allowed into the camera-cutout area, so it sits at the real screen edge.
            if (android.os.Build.VERSION.SDK_INT >= 30)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (android.os.Build.VERSION.SDK_INT >= 28)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(stripText, stripParams)
        stripView = stripText
        makeStripDraggable(stripText, stripParams)
        stripText.viewTreeObserver.addOnGlobalLayoutListener { updateStripBounds() }
        refreshButton()
    }

    /** The overlay's panel look: the icon's charcoal gradient with a faint edge ("night sky" style).
     *  Same sizes as before; only the look changed (the SHAKE search skips our overlay area anyway). */
    private fun nightPanel(radius: Float) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)   // debug build: blue
            intArrayOf(Color.argb(232, 46, 84, 160), Color.argb(232, 14, 26, 62))
        else intArrayOf(Color.argb(232, 62, 62, 70), Color.argb(232, 24, 24, 28))).apply {
        cornerRadius = radius
        setStroke(maxOf(1, (0.8f * resources.displayMetrics.density).toInt()), Color.argb(60, 236, 236, 241))
    }

    /** [base] with a line icon (res/drawable/ic_*.xml) on top, [insetDp] in from each side. */
    private fun withIcon(base: android.graphics.drawable.Drawable, res: Int, tint: Int, insetDp: Int): android.graphics.drawable.Drawable {
        val ic = getDrawable(res)!!.mutate().apply { setTint(tint) }
        val inset = (insetDp * resources.displayMetrics.density).toInt()
        return android.graphics.drawable.LayerDrawable(arrayOf(base, android.graphics.drawable.InsetDrawable(ic, inset)))
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(color)
    }

    private var stripView: View? = null
    private var panel: View? = null
    private var resumeAfterPanel = false

    /** Settings panel over the game. Pauses the macro while open so its taps don't hit the panel. */
    private fun openSettingsPanel() {
        if (panel != null) return
        closeRodPanel()
        val wm = getSystemService(WindowManager::class.java)
        val dp = resources.displayMetrics.density
        val m = MacroService.instance
        resumeAfterPanel = m != null && !m.paused
        if (resumeAfterPanel) {
            m!!.pausedForSettings = true; m.paused = true
            statusText.text = "Paused (settings)"; refreshButton()
        }

        val content = SettingsForm.build(this, onClose = { closeSettingsPanel() })

        // Fit the screen as it is right now (portrait in the app, landscape in Fisch).
        val (bw, bh) = if (android.os.Build.VERSION.SDK_INT >= 30) {
            wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        } else resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        val params = WindowManager.LayoutParams(
            minOf((bw * 0.94f).toInt(), (640 * dp).toInt()), (bh * 0.92f).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            0,  // focusable, so the text boxes can open the keyboard
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        // Back gesture/button closes the panel.
        content.isFocusableInTouchMode = true
        content.setOnKeyListener { _, keyCode, event ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                closeSettingsPanel(); true
            } else false
        }
        wm.addView(content, params)
        content.requestFocus()
        panel = content
    }

    private fun closeSettingsPanel() {
        panel?.let { getSystemService(WindowManager::class.java).removeView(it) }
        panel = null
        refreshButton()  // the active profile may have changed
        val m = MacroService.instance
        if (resumeAfterPanel && m != null) {
            m.paused = false; m.pausedForSettings = false
            statusText.text = "Running"; refreshButton()
        }
        resumeAfterPanel = false
    }

    // ------------------------------------------------------------------ rod switch

    private var rodPanel: View? = null

    /** Rod switch beside the bar: "Auto from rod" plus every config, most recently used first.
     *  Picking a config turns auto-pick off (it would switch back at the next cast); "Auto" turns it on.
     *  Pauses the macro while open, like the settings panel. Tap outside or Back closes it. */
    @SuppressLint("ClickableViewAccessibility")
    /** ⚙-style list beside the bar (rod switch, auto appraise): rows from [fill] = (title, sub, picked, onPick). */
    private fun openListPanel(title: String, fill: ((String, String?, Boolean, () -> Unit) -> Unit) -> Unit) {
        if (rodPanel != null) { closeRodPanel(); return }
        if (panel != null) return
        val wm = getSystemService(WindowManager::class.java)
        val dp = resources.displayMetrics.density
        fun px(v: Float) = (v * dp).toInt()
        val m = MacroService.instance
        resumeAfterPanel = m != null && !m.paused
        if (resumeAfterPanel) {
            m!!.pausedForSettings = true; m.paused = true
            statusText.text = "Paused (settings)"; refreshButton()
        }

        val textColor = Color.rgb(236, 237, 240)
        val muted = Color.rgb(150, 155, 163)
        val accent = Color.rgb(74, 214, 140)   // same green as ▶

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun row(title: String, sub: String?, picked: Boolean, onPick: () -> Unit) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(10f), px(7f), px(10f), px(7f))
                background = GradientDrawable().apply {
                    cornerRadius = 10 * dp
                    setColor(if (picked) Color.argb(46, 74, 214, 140) else Color.TRANSPARENT)
                }
                isClickable = true
                setOnClickListener { onPick() }
            }
            // Picked: a short green bar on the left (no white, nothing round).
            r.addView(View(this).apply {
                background = GradientDrawable().apply { cornerRadius = 2 * dp; setColor(if (picked) accent else Color.TRANSPARENT) }
            }, LinearLayout.LayoutParams(px(3f), px(18f)).apply { marginEnd = px(9f) })
            val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(this).apply {
                this.text = title; textSize = 12.5f; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (picked) accent else textColor)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            if (sub != null) words.addView(TextView(this).apply {
                this.text = sub; textSize = 9.5f; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(muted)
            })
            r.addView(words, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        fill { t, sub, picked, onPick -> row(t, sub, picked, onPick) }

        val header = TextView(this).apply {
            this.text = title; textSize = 11f
            setTextColor(muted)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(px(10f), 0, px(10f), px(6f))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6f), px(8f), px(6f), px(6f))
            background = nightPanel(14 * dp)
            isClickable = true   // taps on the card don't reach the scrim
            addView(header)
            addView(android.widget.ScrollView(this@TapService).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        // Full-screen dark scrim: catches taps outside the card (closes it) so they never reach the game.
        val (sw, sh) = if (android.os.Build.VERSION.SDK_INT >= 30)
            wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        else resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        val bar = overlayBounds
        val cardW = px(230f)
        // As tall as the list needs, up to most of the screen (then it scrolls).
        val inner = View.MeasureSpec.makeMeasureSpec(cardW - px(12f), View.MeasureSpec.EXACTLY)
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        header.measure(inner, free); list.measure(inner, free)
        val cardH = minOf(px(14f) + header.measuredHeight + list.measuredHeight, (sh * 0.86f).toInt())
        val left = ((bar?.right ?: 0) + px(8f)).coerceIn(0, maxOf(0, sw - cardW))
        val top = ((bar?.top ?: px(60f))).coerceIn(px(8f), maxOf(px(8f), sh - cardH - px(8f)))
        val scrim = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            setOnClickListener { closeRodPanel() }
            addView(card, android.widget.FrameLayout.LayoutParams(cardW, cardH).apply { leftMargin = left; topMargin = top })
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                    closeRodPanel(); true
                } else false
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,   // focusable, so Back closes it
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (android.os.Build.VERSION.SDK_INT >= 30)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (android.os.Build.VERSION.SDK_INT >= 28)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(scrim, params)
        scrim.requestFocus()
        rodPanel = scrim
    }

    private fun openRodPanel() {
        val auto = Settings.autoConfig(this)
        val active = Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG
        openListPanel("Switch rod") { row ->
            row("Auto from rod", if (auto) "Reads your hotbar · now $active" else "Reads your hotbar", auto) {
                Settings.setAutoConfig(this, true)
                closeRodPanel()
                toast("Auto-pick on: the config follows the rod in your hotbar")
            }
            for (name in Settings.profileNames(this)) {
                val rods = Settings.rodNamesOf(this, name).take(2).joinToString(", ").ifEmpty { null }
                row(name, rods ?: if (Settings.isDefaultConfig(name)) "Normal bar" else null, !auto && name == active) {
                    Settings.setAutoConfig(this, false)
                    val err = Settings.loadProfile(this, name)
                    closeRodPanel()
                    toast(err ?: "Rod: $name")
                }
            }
        }
    }

    private fun closeRodPanel() {
        val v = rodPanel ?: return
        runCatching { getSystemService(WindowManager::class.java).removeView(v) }
        rodPanel = null
        refreshButton()  // the strip shows the new config
        val m = MacroService.instance
        if (resumeAfterPanel && m != null) {
            m.paused = false; m.pausedForSettings = false
            statusText.text = "Running"; refreshButton()
        }
        resumeAfterPanel = false
    }

    private fun overlayParams(x: Int, y: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    /** The status strip: drag to move, nothing else. Remembers where it was left. */
    @SuppressLint("ClickableViewAccessibility")
    private fun makeStripDraggable(view: View, params: WindowManager.LayoutParams) {
        val wm = getSystemService(WindowManager::class.java)
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var pressDown = -1L   // only a press that went DOWN here moves it (stray touch-ups are ignored)
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; pressDown = e.downTime }
                MotionEvent.ACTION_MOVE -> if (e.downTime == pressDown) {
                    params.x = (startX - (e.rawX - downX)).toInt()   // gravity END: x grows to the left
                    params.y = (startY + (e.rawY - downY)).toInt()
                    wm.updateViewLayout(view, params)
                    view.post { updateStripBounds() }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (e.downTime == pressDown) setStripPos(this, params.x, params.y)
                    pressDown = -1L
                }
            }
            true
        }
    }

    /** Drag to move; tap and (optional) long-press callbacks. */
    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(view: View, params: WindowManager.LayoutParams, window: View,
                              onTap: () -> Unit, onLongPress: (() -> Unit)?) {
        val wm = getSystemService(WindowManager::class.java)
        val slop = 10 * resources.displayMetrics.density
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var longPressed = false
        var pressDown = -1L   // downTime of the press that started on this view
        val longPress = Runnable { if (!moved && onLongPress != null) { longPressed = true; onLongPress() } }

        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    moved = false; longPressed = false; pressDown = e.downTime
                    if (onLongPress != null) main.postDelayed(longPress, 700)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.downTime != pressDown) return@setOnTouchListener true
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true; main.removeCallbacks(longPress)
                    }
                    if (moved) {
                        params.x = startX + dx.toInt(); params.y = startY + dy.toInt()
                        wm.updateViewLayout(window, params)
                        window.post { updateOverlayBounds() }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    // Only a press that also went DOWN here counts. A stray "finger up" from the macro's own
                    // cast gesture can be delivered to this bar - counting it toggled pause by itself.
                    if (e.downTime != pressDown) Log.d("FischMacro", "overlay: ignored a stray touch-up")
                    else if (!moved && !longPressed) onTap()
                    pressDown = -1L
                }
                MotionEvent.ACTION_CANCEL -> { main.removeCallbacks(longPress); pressDown = -1L }
            }
            true
        }
    }

    companion object {
        @Volatile var instance: TapService? = null

        private fun hiddenFile(ctx: android.content.Context) =
            java.io.File(ctx.getExternalFilesDir(null), "overlay_hidden.txt")
        fun overlayHidden(ctx: android.content.Context) = hiddenFile(ctx).exists()

        private fun stripPosFile(ctx: android.content.Context) = java.io.File(ctx.getExternalFilesDir(null), "strip_pos.txt")
        /** Saved status-strip position (x from the right edge, y from the top), or null. */
        fun stripPos(ctx: android.content.Context): Pair<Int, Int>? = runCatching {
            val (x, y) = stripPosFile(ctx).readText().trim().split(",").map { it.trim().toInt() }; x to y
        }.getOrNull()
        fun setStripPos(ctx: android.content.Context, x: Int, y: Int) { runCatching { stripPosFile(ctx).writeText("$x,$y") } }
        fun setOverlayHidden(ctx: android.content.Context, hidden: Boolean) {
            if (hidden) hiddenFile(ctx).writeText("1") else hiddenFile(ctx).delete()
        }
    }
}

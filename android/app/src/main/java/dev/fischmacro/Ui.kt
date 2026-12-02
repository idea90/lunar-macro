package dev.fischmacro

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** Shared look for the app: light grey page, white grouped cards, charcoal accent. */
class Ui(val ctx: Context) {
    companion object {
        // Palette: set by applyTheme() for light or dark mode before any view is built.
        var BG = 0; var CARD = 0; var FIELD = 0; var SEG_TRACK = 0; var SEG_SEL = 0
        var LINE = 0; var STROKE = 0; var TEXT = 0; var SUB = 0; var MUTED = 0
        var ACCENT = 0; var ON_ACCENT = 0; var ACCENT_SOFT = 0; var TRACK = 0
        var GOOD = 0; var BAD = 0; var WARN = 0; var RIPPLE = 0
        var dark = false

        private fun themeFile(ctx: Context) = java.io.File(ctx.getExternalFilesDir(null), "theme.txt")
        /** "system", "light" or "dark". */
        fun themeMode(ctx: Context) = runCatching { themeFile(ctx).readText().trim() }.getOrNull()
            ?.takeIf { it == "light" || it == "dark" } ?: "system"
        fun setThemeMode(ctx: Context, mode: String) { runCatching { themeFile(ctx).writeText(mode) } }

        fun applyTheme(ctx: Context) {
            val systemDark = (ctx.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            dark = when (themeMode(ctx)) { "dark" -> true; "light" -> false; else -> systemDark }
            if (dark) {
                BG = Color.rgb(14, 15, 17); CARD = Color.rgb(27, 28, 31); FIELD = Color.rgb(38, 40, 44)
                SEG_TRACK = Color.rgb(38, 40, 44); SEG_SEL = Color.rgb(64, 66, 72)
                LINE = Color.rgb(44, 46, 50); STROKE = Color.rgb(56, 58, 64)
                TEXT = Color.rgb(237, 238, 240); SUB = Color.rgb(168, 172, 180); MUTED = Color.rgb(122, 127, 136)
                ACCENT = Color.rgb(237, 238, 240); ON_ACCENT = Color.rgb(18, 19, 22); ACCENT_SOFT = Color.rgb(74, 77, 83)
                TRACK = Color.rgb(60, 63, 68)
                GOOD = Color.rgb(60, 193, 127); BAD = Color.rgb(240, 96, 95); WARN = Color.rgb(240, 172, 60)
                RIPPLE = Color.argb(34, 255, 255, 255)
            } else {
                BG = Color.rgb(242, 243, 245); CARD = Color.WHITE; FIELD = Color.rgb(242, 243, 245)
                SEG_TRACK = Color.rgb(230, 232, 235); SEG_SEL = Color.WHITE
                LINE = Color.rgb(233, 235, 238); STROKE = Color.rgb(218, 221, 226)
                TEXT = Color.rgb(24, 26, 30); SUB = Color.rgb(96, 101, 110); MUTED = Color.rgb(140, 146, 156)
                ACCENT = Color.rgb(34, 37, 42); ON_ACCENT = Color.WHITE; ACCENT_SOFT = Color.rgb(150, 154, 162)
                TRACK = Color.rgb(214, 217, 222)
                GOOD = Color.rgb(38, 160, 104); BAD = Color.rgb(222, 70, 72); WARN = Color.rgb(232, 160, 40)
                RIPPLE = Color.argb(26, 0, 0, 0)
            }
        }

        /** Status/navigation bars matching the page (dark icons on a light page). */
        fun styleSystemBars(activity: android.app.Activity) {
            activity.window.decorView  // create the window decor first, or insetsController crashes
            activity.window.statusBarColor = BG
            activity.window.navigationBarColor = BG
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                @Suppress("InlinedApi")
                val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                activity.window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
            }
        }

        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    init { applyTheme(ctx) }

    val dp = ctx.resources.displayMetrics.density
    fun px(v: Float) = (v * dp).toInt()

    fun rounded(color: Int, radius: Float, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius * dp
        stroke?.let { setStroke(px(1f), it) }
    }

    fun pressable(color: Int, radius: Float, stroke: Int? = null): Drawable = RippleDrawable(
        ColorStateList.valueOf(RIPPLE),
        rounded(color, radius, stroke), rounded(Color.WHITE, radius))

    fun text(t: String, size: Float, color: Int = TEXT, face: Typeface = Typeface.DEFAULT) = TextView(ctx).apply {
        text = t; textSize = size; setTextColor(color); typeface = face
    }

    /** Small grey caption above a group card, e.g. "BASIC OPTIONS". */
    fun groupHeader(t: String) = text(t.uppercase(), 11.5f, MUTED, MEDIUM).apply {
        letterSpacing = 0.08f
        setPadding(px(6f), px(14f), px(6f), px(6f))
    }

    /** White rounded card; rows added with [addRow] get hairlines between them. */
    fun card() = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, 16f)
        elevation = 0.5f * dp
    }

    fun LinearLayout.addRow(v: View) {
        if (childCount > 0) addView(View(ctx).apply { setBackgroundColor(LINE) },
            LinearLayout.LayoutParams(MATCH, maxOf(1, px(0.7f))).apply { marginStart = px(16f) })
        addView(v)
    }

    enum class Style { FILLED, OUTLINE, GHOST, DANGER }

    fun button(label: String, style: Style = Style.OUTLINE, onClick: () -> Unit) = TextView(ctx).apply {
        text = label; textSize = 14f; typeface = MEDIUM; gravity = Gravity.CENTER
        setPadding(px(18f), px(11f), px(18f), px(11f))
        when (style) {
            Style.FILLED -> { setTextColor(ON_ACCENT); background = pressable(ACCENT, 12f) }
            Style.OUTLINE -> { setTextColor(TEXT); background = pressable(CARD, 12f, STROKE) }
            Style.GHOST -> { setTextColor(SUB); background = pressable(Color.TRANSPARENT, 12f) }
            Style.DANGER -> { setTextColor(BAD); background = pressable(Color.TRANSPARENT, 12f) }
        }
        setOnClickListener { onClick() }
    }

    /** Round grey icon button (✕, ◑ ...). */
    fun iconButton(glyph: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = glyph; textSize = 14f; setTextColor(SUB); gravity = Gravity.CENTER
        background = pressable(SEG_TRACK, 18f)
        setOnClickListener { onClick() }
    }

    /**
     * Segmented control: grey track, the selected segment is a raised white pill.
     * [fill] = segments share the width equally (for few, short options).
     */
    class Segmented(val view: View, val select: (Int) -> Unit)

    fun segmented(labels: List<String>, fill: Boolean, onSelect: (Int) -> Unit): Segmented {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(SEG_TRACK, 12f)
            setPadding(px(3f), px(3f), px(3f), px(3f))
        }
        val segs = labels.mapIndexed { i, l ->
            TextView(ctx).apply {
                text = l; textSize = 13f; gravity = Gravity.CENTER; maxLines = 1
                setPadding(px(14f), px(7f), px(14f), px(7f))
                setOnClickListener { onSelect(i) }
            }.also {
                row.addView(it, if (fill) LinearLayout.LayoutParams(0, WRAP, 1f) else LinearLayout.LayoutParams(WRAP, WRAP))
            }
        }
        val select = { idx: Int ->
            segs.forEachIndexed { j, t ->
                val on = j == idx
                t.setTextColor(if (on) TEXT else SUB)
                t.typeface = if (on) MEDIUM else Typeface.DEFAULT
                t.background = if (on) rounded(SEG_SEL, 10f) else pressable(Color.TRANSPARENT, 10f)
                t.elevation = if (on) 1.5f * dp else 0f
            }
        }
        val view: View = if (fill) row else HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(row, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        return Segmented(view, select)
    }

    /** iOS-style switch. Returns the view and a painter for the on/off state. */
    fun switch(onToggle: () -> Unit): Pair<View, (Boolean) -> Unit> {
        val knob = View(ctx).apply { background = rounded(Color.WHITE, 12f); elevation = 2f * dp }
        val track = FrameLayout(ctx).apply {
            addView(knob, FrameLayout.LayoutParams(px(24f), px(24f)).apply { setMargins(px(3f), px(3f), px(3f), px(3f)) })
            setOnClickListener { onToggle() }
        }
        val paint = { on: Boolean ->
            track.background = rounded(if (on) ACCENT else TRACK, 15f)
            (knob.layoutParams as FrameLayout.LayoutParams).gravity =
                (if (on) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            knob.requestLayout()
        }
        track.layoutParams = LinearLayout.LayoutParams(px(51f), px(30f))
        return track to paint
    }

    /** Small coloured dot for statuses. */
    fun dot(color: Int) = View(ctx).apply {
        background = rounded(color, 4f)
        layoutParams = LinearLayout.LayoutParams(px(8f), px(8f)).apply { marginEnd = px(8f) }
    }
}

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

/**
 * Shared "night sky" look (matches the icon and banner in art/): a gradient page with faint stars
 * (StarfieldView), see-through cards with a hairline edge, and moon-silver accents.
 */
class Ui(val ctx: Context) {
    companion object {
        // Palette: set by applyTheme() for light or dark mode before any view is built.
        var BG = 0; var CARD = 0; var FIELD = 0; var SEG_TRACK = 0; var SEG_SEL = 0
        var LINE = 0; var STROKE = 0; var TEXT = 0; var SUB = 0; var MUTED = 0
        var ACCENT = 0; var ON_ACCENT = 0; var ACCENT_SOFT = 0; var TRACK = 0
        var GOOD = 0; var BAD = 0; var WARN = 0; var RIPPLE = 0
        var PAGE_TOP = 0; var PAGE_BOTTOM = 0; var STAR = 0
        /** The moon's silver gradient (icon artwork): light top-left to darker bottom-right. */
        var MOON_LIGHT = Color.rgb(236, 236, 241); var MOON_DARK = Color.rgb(166, 166, 175)
        /** Debug builds are blue (like the debug icon) so they can't be mistaken for the release app. */
        var debugBuild = false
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
            debugBuild = ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
            MOON_LIGHT = if (debugBuild) Color.rgb(222, 234, 255) else Color.rgb(236, 236, 241)
            MOON_DARK = if (debugBuild) Color.rgb(140, 170, 232) else Color.rgb(166, 166, 175)
            if (dark) {
                // Night: the icon's charcoal gradient, silver moonlight.
                PAGE_TOP = Color.rgb(44, 44, 50); PAGE_BOTTOM = Color.rgb(14, 14, 17); STAR = Color.rgb(205, 205, 214)
                BG = Color.rgb(22, 22, 26); CARD = Color.argb(205, 36, 36, 41); FIELD = Color.rgb(46, 46, 52)
                SEG_TRACK = Color.argb(220, 40, 40, 46); SEG_SEL = Color.rgb(74, 74, 82)
                LINE = Color.argb(26, 255, 255, 255); STROKE = Color.argb(38, 255, 255, 255)
                TEXT = Color.rgb(242, 242, 246); SUB = Color.rgb(172, 172, 182); MUTED = Color.rgb(122, 122, 134)
                ACCENT = MOON_LIGHT; ON_ACCENT = Color.rgb(24, 24, 28); ACCENT_SOFT = Color.rgb(82, 82, 90)
                TRACK = Color.rgb(60, 60, 68)
                GOOD = Color.rgb(112, 222, 164); BAD = Color.rgb(246, 116, 116); WARN = Color.rgb(246, 192, 94)
                RIPPLE = Color.argb(34, 255, 255, 255)
            } else {
                // Day: pale silver sky with grey stars.
                PAGE_TOP = Color.rgb(248, 248, 251); PAGE_BOTTOM = Color.rgb(226, 226, 233); STAR = Color.rgb(120, 120, 134)
                BG = Color.rgb(240, 240, 245); CARD = Color.argb(232, 255, 255, 255); FIELD = Color.rgb(238, 238, 243)
                SEG_TRACK = Color.argb(230, 226, 226, 233); SEG_SEL = Color.WHITE
                LINE = Color.argb(20, 0, 0, 0); STROKE = Color.argb(30, 0, 0, 0)
                TEXT = Color.rgb(26, 26, 32); SUB = Color.rgb(92, 92, 104); MUTED = Color.rgb(142, 142, 154)
                ACCENT = Color.rgb(40, 40, 48); ON_ACCENT = Color.WHITE; ACCENT_SOFT = Color.rgb(160, 160, 170)
                TRACK = Color.rgb(212, 212, 220)
                GOOD = Color.rgb(30, 160, 100); BAD = Color.rgb(222, 70, 72); WARN = Color.rgb(222, 150, 30)
                RIPPLE = Color.argb(26, 0, 0, 0)
            }
            if (debugBuild) {
                // Blue night (debug icon: #3A77DF -> #162A61).
                if (dark) {
                    PAGE_TOP = Color.rgb(36, 66, 132); PAGE_BOTTOM = Color.rgb(8, 15, 38); STAR = Color.rgb(196, 214, 255)
                    BG = Color.rgb(14, 24, 52); CARD = Color.argb(205, 22, 38, 80); FIELD = Color.rgb(34, 56, 106)
                    SEG_TRACK = Color.argb(220, 26, 44, 90); SEG_SEL = Color.rgb(58, 92, 166)
                    ACCENT = MOON_LIGHT; ACCENT_SOFT = Color.rgb(62, 86, 140); TRACK = Color.rgb(46, 68, 118)
                    SUB = Color.rgb(170, 186, 220); MUTED = Color.rgb(118, 136, 176)
                } else {
                    PAGE_TOP = Color.rgb(242, 247, 255); PAGE_BOTTOM = Color.rgb(208, 222, 250); STAR = Color.rgb(96, 128, 200)
                    BG = Color.rgb(234, 241, 255); CARD = Color.argb(232, 255, 255, 255); FIELD = Color.rgb(230, 238, 254)
                    SEG_TRACK = Color.argb(230, 216, 228, 252); ACCENT = Color.rgb(36, 74, 160); ACCENT_SOFT = Color.rgb(150, 172, 220)
                    TRACK = Color.rgb(200, 214, 244); SUB = Color.rgb(70, 88, 128); MUTED = Color.rgb(122, 140, 180)
                }
            }
        }

        /** Status/navigation bars matching the page (dark icons on a light page). */
        fun styleSystemBars(activity: android.app.Activity) {
            activity.window.decorView  // create the window decor first, or insetsController crashes
            activity.window.statusBarColor = PAGE_TOP
            activity.window.navigationBarColor = PAGE_BOTTOM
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

    /** See-through rounded card with a hairline edge; rows added with [addRow] get hairlines between them. */
    fun card() = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, 20f, STROKE)
        clipToOutline = true
    }

    /** The page gradient as a drawable (for panels without a StarfieldView behind them). */
    fun page(radius: Float = 0f) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(PAGE_TOP, PAGE_BOTTOM)).apply {
        cornerRadius = radius * dp
    }

    /** Silver moon gradient (dark mode) or solid accent (light mode), for the main buttons. */
    fun accentFill(radius: Float): Drawable = if (dark)
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(MOON_LIGHT, MOON_DARK)).apply { cornerRadius = radius * dp }
        else rounded(ACCENT, radius)

    /** Small rounded pill: optional status dot, text, optional chevron. */
    fun pill(label: String, dotColor: Int?, chevron: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(px(12f), px(7f), px(if (chevron) 9f else 13f), px(7f))
        background = pressable(CARD, 16f, STROKE)
        if (dotColor != null) addView(dot(dotColor).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = px(7f) })
        addView(text(label, 13f, TEXT, MEDIUM).apply { maxLines = 1 })
        if (chevron) addView(icon(R.drawable.ic_chevron_right, MUTED, 15f).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = px(4f) })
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
            Style.FILLED -> { setTextColor(ON_ACCENT); background = RippleDrawable(ColorStateList.valueOf(RIPPLE), accentFill(12f), rounded(Color.WHITE, 12f)) }
            Style.OUTLINE -> { setTextColor(TEXT); background = pressable(CARD, 12f, STROKE) }
            Style.GHOST -> { setTextColor(SUB); background = pressable(Color.TRANSPARENT, 12f) }
            Style.DANGER -> { setTextColor(BAD); background = pressable(Color.TRANSPARENT, 12f) }
        }
        setOnClickListener { onClick() }
    }

    /** A line icon (res/drawable/ic_*.xml) tinted [color]. */
    fun tinted(res: Int, color: Int): Drawable = ctx.getDrawable(res)!!.mutate().apply { setTint(color) }

    /** A line icon as a view, [size] dp square. */
    fun icon(res: Int, color: Int = SUB, size: Float = 20f) = android.widget.ImageView(ctx).apply {
        setImageDrawable(tinted(res, color))
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    /** Round icon button (close, hide, theme...). */
    fun iconButton(res: Int, onClick: () -> Unit) = android.widget.ImageView(ctx).apply {
        setImageDrawable(tinted(res, SUB))
        setPadding(px(9f), px(9f), px(9f), px(9f))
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
        val knob = View(ctx).apply { elevation = 2f * dp }
        val track = FrameLayout(ctx).apply {
            addView(knob, FrameLayout.LayoutParams(px(24f), px(24f)).apply { setMargins(px(3f), px(3f), px(3f), px(3f)) })
            setOnClickListener { onToggle() }
        }
        val paint = { on: Boolean ->
            track.background = if (on) accentFill(15f) else rounded(TRACK, 15f)
            knob.background = rounded(if (on && dark) ON_ACCENT else Color.WHITE, 12f)   // dark knob on the silver track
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

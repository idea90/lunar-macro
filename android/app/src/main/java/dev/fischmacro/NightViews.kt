package dev.fischmacro

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * "Night sky" look, matching the app icon and banner (art/): a gradient page with faint stars, and the
 * moon power button with the icon's ring of dots.
 */

/** Page background: the page gradient plus faint stars and a few 4-point sparkles (fixed layout per size). */
class StarfieldView(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var stars = FloatArray(0)          // x, y, radius, alpha
    private var sparkles = FloatArray(0)       // x, y, size, alpha
    private var bg: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val rnd = java.util.Random(7)
        val n = (w * h / (dp * dp * 1400f)).toInt().coerceIn(20, 400)
        stars = FloatArray(n * 4) { i ->
            when (i % 4) { 0 -> rnd.nextFloat() * w; 1 -> rnd.nextFloat() * h
                2 -> (0.5f + rnd.nextFloat() * 1.0f) * dp; else -> 25f + rnd.nextFloat() * 110f }
        }
        sparkles = FloatArray(7 * 4) { i ->
            when (i % 4) { 0 -> rnd.nextFloat() * w; 1 -> rnd.nextFloat() * h * 0.7f
                2 -> (3f + rnd.nextFloat() * 5f) * dp; else -> 90f + rnd.nextFloat() * 110f }
        }
        bg = LinearGradient(0f, 0f, 0f, h.toFloat(), Ui.PAGE_TOP, Ui.PAGE_BOTTOM, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        paint.shader = bg; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint); paint.shader = null
        val star = Ui.STAR
        for (i in stars.indices step 4) {
            paint.color = Color.argb(stars[i + 3].toInt(), Color.red(star), Color.green(star), Color.blue(star))
            c.drawCircle(stars[i], stars[i + 1], stars[i + 2], paint)
        }
        for (i in sparkles.indices step 4) {
            paint.color = Color.argb(sparkles[i + 3].toInt(), Color.red(star), Color.green(star), Color.blue(star))
            c.drawPath(sparkle(sparkles[i], sparkles[i + 1], sparkles[i + 2]), paint)
        }
    }

    companion object {
        /** The icon's 4-point star: concave sides between 4 tips. */
        fun sparkle(x: Float, y: Float, r: Float) = Path().apply {
            val k = r * 0.22f
            moveTo(x, y - r)
            quadTo(x + k, y - k, x + r, y); quadTo(x + k, y + k, x, y + r)
            quadTo(x - k, y + k, x - r, y); quadTo(x - k, y - k, x, y - r); close()
        }
    }
}

/**
 * The big round moon button (main screen): a disc with a power symbol inside a thin ring and the icon's
 * ring of dots. On = silver moonlit disc with a soft glow and slowly turning dots; off = dark disc.
 */
@SuppressLint("ClickableViewAccessibility")
class MoonButton(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    var on = false; private set
    private var spin = 0f
    private val spinner = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 90_000L; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { spin = it.animatedValue as Float; invalidate() }
    }

    init {
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
    }

    fun setState(on: Boolean, enabled: Boolean) {
        this.on = on; alpha = if (enabled) 1f else 0.45f
        if (on && isAttachedToWindow) { if (!spinner.isStarted) spinner.start() } else spinner.cancel()
        invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (on) spinner.start() }
    override fun onDetachedFromWindow() { spinner.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat(); val cx = width / 2f; val cy = height / 2f
        val silver = Ui.MOON_LIGHT
        // Glow behind the disc when on.
        if (on) {
            paint.shader = RadialGradient(cx, cy, s * 0.48f, intArrayOf(Color.argb(70, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, s * 0.48f, paint); paint.shader = null
        }
        // Ring of dots (24, the 4 cardinal ones bigger), turning slowly when on.
        val dotA = if (on) 200 else 90
        for (i in 0 until 24) {
            val a = Math.toRadians((i * 15 + spin).toDouble())
            val r = if (i % 6 == 0) 2.6f * dp else 1.7f * dp
            paint.color = Color.argb(dotA, Color.red(silver), Color.green(silver), Color.blue(silver))
            c.drawCircle(cx + (s * 0.44f * cos(a)).toFloat(), cy + (s * 0.44f * sin(a)).toFloat(), r, paint)
        }
        // Thin ring.
        stroke.strokeWidth = 1.2f * dp; stroke.color = Color.argb(if (on) 110 else 60, 255, 255, 255); stroke.shader = null
        c.drawCircle(cx, cy, s * 0.355f, stroke)
        // Disc.
        val dr = s * 0.29f
        paint.shader = if (on) LinearGradient(cx - dr, cy - dr, cx + dr, cy + dr, Ui.MOON_LIGHT, Ui.MOON_DARK, Shader.TileMode.CLAMP)
                       else LinearGradient(0f, cy - dr, 0f, cy + dr, Color.rgb(58, 58, 65), Color.rgb(34, 34, 39), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, dr, paint); paint.shader = null
        if (!on) { stroke.color = Color.argb(50, 255, 255, 255); stroke.strokeWidth = 1f * dp; c.drawCircle(cx, cy, dr, stroke) }
        // Power symbol.
        stroke.strokeWidth = 3.4f * dp
        stroke.color = if (on) Color.rgb(30, 30, 35) else Color.rgb(214, 214, 222)
        val pr = dr * 0.42f
        c.drawArc(RectF(cx - pr, cy - pr, cx + pr, cy + pr), -60f, 300f, false, stroke)
        c.drawLine(cx, cy - pr * 1.25f, cx, cy - pr * 0.15f, stroke)
    }
}

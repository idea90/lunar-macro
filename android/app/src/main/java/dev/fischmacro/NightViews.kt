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

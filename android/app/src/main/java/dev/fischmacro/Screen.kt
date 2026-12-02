package dev.fischmacro

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.view.WindowManager

object Screen {
    /** Full physical screen size, forced to landscape (Fisch is played in landscape). */
    fun landscapeSize(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(WindowManager::class.java)
        val (a, b) = if (Build.VERSION.SDK_INT >= 30) {
            val r = wm.maximumWindowMetrics.bounds
            r.width() to r.height()
        } else {
            val p = Point()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(p)
            p.x to p.y
        }
        return maxOf(a, b) to minOf(a, b)
    }
}

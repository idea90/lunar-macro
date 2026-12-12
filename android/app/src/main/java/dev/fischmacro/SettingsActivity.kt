package dev.fischmacro

import android.app.Activity
import android.os.Bundle
import android.widget.FrameLayout

/** The app's Settings screen (the same UI also opens in-game from the ⚙ overlay). */
class SettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        Ui.styleSystemBars(this)
        val pad = (12 * resources.displayMetrics.density).toInt()
        setContentView(FrameLayout(this).apply {
            background = Ui(this@SettingsActivity).page()
            setOnApplyWindowInsetsListener { v, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                    v.setPadding(0, bars.top + pad / 2, 0, bars.bottom)
                } else @Suppress("DEPRECATION") v.setPadding(0, insets.systemWindowInsetTop + pad / 2, 0, insets.systemWindowInsetBottom)
                insets
            }
            addView(SettingsForm.build(this@SettingsActivity, onClose = { finish() }, startTab = intent.getIntExtra(EXTRA_TAB, 1)))
        })
    }

    companion object { const val EXTRA_TAB = "tab" }
}

package dev.fischmacro

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.fischmacro.Ui.Companion.BAD
import dev.fischmacro.Ui.Companion.BOLD
import dev.fischmacro.Ui.Companion.GOOD
import dev.fischmacro.Ui.Companion.MATCH
import dev.fischmacro.Ui.Companion.MEDIUM
import dev.fischmacro.Ui.Companion.MUTED
import dev.fischmacro.Ui.Companion.SUB
import dev.fischmacro.Ui.Companion.TEXT
import dev.fischmacro.Ui.Companion.WRAP

/**
 * Home screen, "night sky" style: logo header, a hero card with the moon power button (shows/hides the
 * in-game overlay), status pills, options and a fold-out how-to.
 */
class MainActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var moon: MoonButton
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var pills: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable { override fun run() { refresh(); main.postDelayed(this, 1000) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ui = Ui(this)
        Ui.styleSystemBars(this)
        val px = ui::px

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20f), px(18f), px(20f), px(32f))

            // ---- header: logo, name, tagline, light/dark toggle
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.logo) },
                    LinearLayout.LayoutParams(px(46f), px(46f)).apply { marginEnd = px(12f) })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text("Lunar Macro", 24f, TEXT, BOLD).apply { letterSpacing = -0.01f })
                    addView(ui.text("Your best macro for your phone", 12.5f, SUB))
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.iconButton(if (Ui.dark) R.drawable.ic_sun else R.drawable.ic_moon) {
                    Ui.setThemeMode(this@MainActivity, if (Ui.dark) "light" else "dark")
                    recreate()
                }, LinearLayout.LayoutParams(px(40f), px(40f)))
            })

            // ---- hero: the moon power button = in-game overlay on/off
            addView(ui.card().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(20f), px(14f), px(20f), px(22f))
                moon = MoonButton(this@MainActivity).apply { setOnClickListener { onMoonTap() } }
                addView(moon, LinearLayout.LayoutParams(px(200f), px(200f)))
                heroTitle = ui.text("", 20f, TEXT, BOLD).apply { gravity = Gravity.CENTER }
                addView(heroTitle, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(2f) })
                heroSub = ui.text("", 13f, SUB).apply { gravity = Gravity.CENTER; setPadding(px(8f), px(4f), px(8f), 0) }
                addView(heroSub)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(20f) })

            // ---- status pills (filled in by refresh)
            pills = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            addView(android.widget.HorizontalScrollView(this@MainActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(pills)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14f) })

            // ---- options
            addView(ui.groupHeader("Options"))
            addView(ui.card().apply {
                lateinit var paintAuto: (Boolean) -> Unit
                val (asw, ap) = ui.switch {
                    val on = !Settings.autoConfig(this@MainActivity)
                    Settings.setAutoConfig(this@MainActivity, on); paintAuto(on)
                }
                paintAuto = ap; ap(Settings.autoConfig(this@MainActivity))
                with(ui) {
                    addRow(optionRow(R.drawable.ic_sparkles, "Auto-pick config from rod", "Reads the rod name in your hotbar before each cast") { asw.performClick() }
                        .apply { addView(asw) })
                    addRow(optionRow(R.drawable.ic_sliders, "Settings", "Configs, rods and fine-tuning") {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }.apply { addView(ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)) })
                    addRow(optionRow(R.drawable.ic_tap, "Tap permission", "Accessibility → Lunar Macro") {
                        startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
                    }.apply { addView(ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)) })
                }
            })

            // ---- how to (folds out)
            addView(ui.groupHeader("How to use"))
            addView(ui.card().apply {
                val steps = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
                val chevron = ui.icon(R.drawable.ic_chevron_down, MUTED, 18f)
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(16f), px(14f), px(16f), px(14f))
                    background = ui.pressable(android.graphics.Color.TRANSPARENT, 20f)
                    addView(ui.text("4 quick steps", 15f, TEXT, MEDIUM), LinearLayout.LayoutParams(0, WRAP, 1f))
                    addView(chevron)
                    setOnClickListener {
                        val open = steps.visibility != View.VISIBLE
                        steps.visibility = if (open) View.VISIBLE else View.GONE
                        chevron.animate().rotation(if (open) 180f else 0f).setDuration(180).start()
                    }
                })
                listOf(
                    "Turn on the tap permission (Accessibility → Lunar Macro).",
                    "Pick your rod's config in Settings, or turn on auto-pick.",
                    "Tap the moon to show the floating bar, open Fisch, tap ▶ and choose \"Entire screen\".",
                    "Tap ▶ again to pause, hold ▶ to stop. ⚙ opens settings, hold ⚙ to hide. Drag the bar to move it.",
                ).forEachIndexed { i, step ->
                    steps.addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(px(16f), px(4f), px(16f), px(12f))
                        addView(ui.text("${i + 1}", 12f, Ui.ON_ACCENT, MEDIUM).apply {
                            gravity = Gravity.CENTER; background = ui.accentFill(11f)
                        }, LinearLayout.LayoutParams(px(22f), px(22f)).apply { marginEnd = px(12f) })
                        addView(ui.text(step, 13.5f, SUB), LinearLayout.LayoutParams(0, WRAP, 1f))
                    })
                }
                addView(steps)
            })

            addView(ui.text("v" + runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty(),
                11f, MUTED).apply { gravity = Gravity.CENTER; setPadding(0, px(18f), 0, 0) }, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    v.setPadding(0, bars.top, 0, bars.bottom)
                } else @Suppress("DEPRECATION") v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(FrameLayout(this).apply {
            addView(StarfieldView(this@MainActivity), FrameLayout.LayoutParams(MATCH, MATCH))
            addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        })
    }

    /** Icon bubble + title/subtitle; the caller adds the control on the right. */
    private fun optionRow(icon: Int, title: String, sub: String, onClick: () -> Unit) = LinearLayout(this).apply {
        val px = ui::px
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14f), px(12f), px(14f), px(12f))
        background = ui.pressable(android.graphics.Color.TRANSPARENT, 20f)
        setOnClickListener { onClick() }
        addView(ui.icon(icon, TEXT).apply {
            setPadding(px(8f), px(8f), px(8f), px(8f)); background = ui.rounded(Ui.FIELD, 12f)
        }, LinearLayout.LayoutParams(px(36f), px(36f)).apply { marginEnd = px(12f) })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(title, 15.5f, TEXT, MEDIUM))
            addView(ui.text(sub, 12f, MUTED))
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(10f) })
    }

    private fun onMoonTap() {
        val svc = TapService.instance
        if (svc == null) { toast("Turn on the tap permission first"); startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)); return }
        svc.setOverlayVisible(!svc.overlayShowing)
        main.postDelayed({ refresh() }, 300)
    }

    override fun onResume() { super.onResume(); main.post(ticker) }
    override fun onPause() { main.removeCallbacks(ticker); super.onPause() }

    private fun refresh() {
        val tapOn = TapService.instance != null
        val overlayOn = TapService.instance?.overlayShowing == true
        val m = MacroService.instance
        if (moon.on != overlayOn || moon.alpha != (if (tapOn) 1f else 0.45f)) moon.setState(overlayOn, tapOn)
        heroTitle.text = when { !tapOn -> "Tap permission is off"; overlayOn -> "Overlay is on"; else -> "Overlay is off" }
        heroSub.text = when {
            !tapOn -> "Tap the moon to turn it on in Accessibility"
            m != null && !m.paused -> "Macro running — fishing for you"
            overlayOn -> "Open Fisch and tap ▶ on the floating bar"
            else -> "Tap the moon to show the floating bar"
        }
        pills.removeAllViews()
        fun addPill(v: View) = pills.addView(v, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = ui.px(8f) })
        addPill(ui.pill(if (tapOn) "Taps on" else "Taps off", if (tapOn) GOOD else BAD).apply {
            setOnClickListener { startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        addPill(ui.pill(when { m == null -> "Stopped"; m.paused -> "Paused"; else -> "Running" },
            when { m == null -> MUTED; m.paused -> Ui.WARN; else -> GOOD }))
        addPill(ui.pill(Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG, null, chevron = true).apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        })
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

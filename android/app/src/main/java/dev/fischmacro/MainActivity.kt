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
 * Home screen, "night sky" style: header, one switch card (floating bar + screen share on/off) with a
 * single status line, options and a fold-out how-to.
 */
class MainActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var paintMain: (Boolean) -> Unit
    private lateinit var mainCard: LinearLayout
    private lateinit var stateDot: View
    private lateinit var stateText: TextView
    private lateinit var hintText: TextView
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
                addView(ui.text("Lunar Macro", 24f, TEXT, BOLD).apply { letterSpacing = -0.01f },
                    LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.iconButton(if (Ui.dark) R.drawable.ic_sun else R.drawable.ic_moon) {
                    Ui.setThemeMode(this@MainActivity, if (Ui.dark) "light" else "dark")
                    recreate()
                }, LinearLayout.LayoutParams(px(40f), px(40f)))
            })

            // ---- the main switch: floating bar + screen share. Title and one status line left, switch right.
            mainCard = ui.card().apply {
                setPadding(px(18f), px(16f), px(16f), px(16f))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text("Floating bar", 17f, TEXT, MEDIUM))
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, px(4f), 0, 0)
                            stateDot = ui.dot(MUTED); addView(stateDot)
                            stateText = ui.text("", 13f, SUB); addView(stateText)
                        })
                    }, LinearLayout.LayoutParams(0, WRAP, 1f))
                    val (sw, paint) = ui.switch { onMainSwitch() }
                    paintMain = paint
                    addView(sw)
                })
                // the hint doubles as the "allow screen share" action when that's what's missing
                hintText = ui.text("", 12.5f, MUTED).apply {
                    setPadding(0, px(10f), 0, 0)
                    setOnClickListener { if (TapService.instance?.overlayShowing == true && MacroService.instance == null) allowShare() else onMainSwitch() }
                }
                addView(hintText)
                setOnClickListener { onMainSwitch() }
            }
            addView(mainCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(20f) })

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
                    lateinit var paintQuick: (Boolean) -> Unit
                    val (qsw, qp) = ui.switch {
                        val on = !Settings.quickCast(this@MainActivity)
                        Settings.setQuickCast(this@MainActivity, on); paintQuick(on)
                    }
                    paintQuick = qp; qp(Settings.quickCast(this@MainActivity))
                    addRow(optionRow(R.drawable.ic_tap, "Quick cast", "Short 0.3 s hold (faster). Off = hold for a Perfect cast") { qsw.performClick() }
                        .apply { addView(qsw) })
                    addRow(optionRow(R.drawable.ic_sliders, "Settings", "Configs, rods and fine-tuning") {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }.apply { addView(ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)) })
                    addRow(optionRow(R.drawable.ic_share, "Export log", "Save what the macro did lately and share it, to report a problem") {
                        runCatching { LogBook.export(this@MainActivity) }
                            .onSuccess { toast("Saved to $it") }.onFailure { toast("Couldn't export the log: ${it.message}") }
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
                    "Switch on \"Floating bar\": it shows the bar and asks to share your screen. Choose \"Entire screen\", then open Fisch and tap ▶.",
                    "Tap ▶ again to pause, hold ▶ to stop. ⚙ opens settings. ✕ hides the bar and stops the screen share. Drag the bar to move it.",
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

    /** Screen-share consent from the app: the macro then waits, paused, for ▶ in game. */
    private fun allowShare() {
        if (MacroService.instance != null) { toast("Already allowed - open Fisch and tap ▶"); return }
        startActivity(Intent(this, ProjectionActivity::class.java).putExtra(MacroService.EXTRA_START_PAUSED, true))
    }

    private fun onMainSwitch() {
        val svc = TapService.instance
        if (svc == null) { toast("Turn on the tap permission first"); startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)); return }
        val on = !svc.overlayShowing
        svc.setOverlayVisible(on)
        // The switch also starts / ends the screen share: on = ask for it (macro waits paused for ▶), off = stop.
        if (on && MacroService.instance == null) allowShare()
        if (!on && MacroService.instance != null)
            startService(Intent(this, MacroService::class.java).setAction(MacroService.ACTION_STOP))
        main.postDelayed({ refresh() }, 300)
    }

    override fun onResume() { super.onResume(); main.post(ticker) }
    override fun onPause() { main.removeCallbacks(ticker); super.onPause() }

    private fun refresh() {
        val tapOn = TapService.instance != null
        val overlayOn = TapService.instance?.overlayShowing == true
        val m = MacroService.instance
        val config = Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG
        paintMain(overlayOn)
        mainCard.alpha = if (tapOn) 1f else 0.6f
        // one status line, one hint (only when there's something to do)
        val (color, state, hint) = when {
            !tapOn -> Triple(BAD, "Tap permission is off", "Turn on Lunar Macro in Accessibility (below) first.")
            !overlayOn -> Triple(MUTED, "Off", "")
            m == null -> Triple(Ui.WARN, "On · screen share not allowed", "Tap here to allow screen share.")
            m.armed -> Triple(GOOD, "Ready · $config", "Open Fisch and tap ▶ on the bar.")
            m.paused -> Triple(Ui.WARN, "Paused · $config", "")
            else -> Triple(GOOD, "Fishing · $config", "")
        }
        stateDot.background = ui.rounded(color, 4f)
        stateText.text = state
        hintText.text = hint
        hintText.setTextColor(if (overlayOn && m == null && tapOn) TEXT else MUTED)
        hintText.visibility = if (hint.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

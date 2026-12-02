package dev.fischmacro

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.fischmacro.Ui.Companion.BG
import dev.fischmacro.Ui.Companion.BOLD
import dev.fischmacro.Ui.Companion.GOOD
import dev.fischmacro.Ui.Companion.BAD
import dev.fischmacro.Ui.Companion.MATCH
import dev.fischmacro.Ui.Companion.MEDIUM
import dev.fischmacro.Ui.Companion.MUTED
import dev.fischmacro.Ui.Companion.SUB
import dev.fischmacro.Ui.Companion.TEXT
import dev.fischmacro.Ui.Companion.WRAP

class MainActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var permDot: View
    private lateinit var permValue: TextView
    private lateinit var macroDot: View
    private lateinit var macroValue: TextView
    private lateinit var configValue: TextView
    private lateinit var paintOverlaySwitch: (Boolean) -> Unit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ui = Ui(this)
        Ui.styleSystemBars(this)
        val px = ui::px

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20f), px(28f), px(20f), px(32f))

            // Title with a light/dark toggle on the right.
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("Lunar Macro", 30f, TEXT, BOLD), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.iconButton(if (Ui.dark) "☀" else "☾") {
                    Ui.setThemeMode(this@MainActivity, if (Ui.dark) "light" else "dark")
                    recreate()
                }.apply { textSize = 18f }, LinearLayout.LayoutParams(px(42f), px(42f)))
            })
            addView(ui.text("Auto cast, shake and reel", 14f, SUB).apply { setPadding(0, px(2f), 0, px(8f)) })

            // ---- overlay
            addView(ui.groupHeader("Overlay"))
            addView(ui.card().apply {
                val (sw, paint) = ui.switch {
                    val svc = TapService.instance
                    if (svc == null) toast("Turn on the tap permission first")
                    else { svc.setOverlayVisible(!svc.overlayShowing); window.decorView.postDelayed({ refresh() }, 300) }
                }
                paintOverlaySwitch = paint
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(16f), px(12f), px(14f), px(12f))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text("In-game overlay", 16f, TEXT, MEDIUM))
                        addView(ui.text("The floating bar you run the macro from", 12f, MUTED))
                    }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(12f) })
                    addView(sw)
                    setOnClickListener { sw.performClick() }
                })
                // Auto-pick the config from the rod's name in the hotbar.
                lateinit var paintAuto: (Boolean) -> Unit
                val (asw, ap) = ui.switch {
                    val on = !Settings.autoConfig(this@MainActivity)
                    Settings.setAutoConfig(this@MainActivity, on); paintAuto(on)
                }
                paintAuto = ap; ap(Settings.autoConfig(this@MainActivity))
                with(ui) {
                    addRow(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(px(16f), px(12f), px(14f), px(12f))
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(ui.text("Auto-pick config from rod", 16f, TEXT, MEDIUM))
                            addView(ui.text("Reads the rod name in your hotbar before each cast", 12f, MUTED))
                        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(12f) })
                        addView(asw)
                        setOnClickListener { asw.performClick() }
                    })
                }
            })

            // ---- status
            addView(ui.groupHeader("Status"))
            addView(ui.card().apply {
                with(ui) {
                    addRow(statusRow("Tap permission", onClick = {
                        startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
                    }) { d, v -> permDot = d; permValue = v })
                    addRow(statusRow("Macro", onClick = null) { d, v -> macroDot = d; macroValue = v })
                    addRow(statusRow("Active config", onClick = {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }, dot = false) { _, v -> configValue = v })
                }
            })

            // ---- how to
            addView(ui.groupHeader("How to use"))
            addView(ui.card().apply {
                listOf(
                    "Turn on the tap permission (Accessibility → Lunar Macro).",
                    "Pick your rod's config in Settings.",
                    "Turn on the overlay above, open Fisch, tap ▶ and choose \"Entire screen\".",
                    "Tap ▶ again to pause, hold ▶ to stop. ⚙ opens settings, hold ⚙ to hide. Drag the bar to move it.",
                ).forEachIndexed { i, step ->
                    with(ui) {
                        addRow(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(px(16f), px(12f), px(16f), px(12f))
                            addView(ui.text("${i + 1}", 12f, SUB, MEDIUM).apply {
                                gravity = Gravity.CENTER
                                background = ui.rounded(Ui.FIELD, 11f)
                            }, LinearLayout.LayoutParams(px(22f), px(22f)).apply { marginEnd = px(12f) })
                            addView(ui.text(step, 13.5f, SUB), LinearLayout.LayoutParams(0, WRAP, 1f))
                        })
                    }
                }
            })
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(BG)
            isVerticalScrollBarEnabled = false
            addView(col)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    v.setPadding(0, bars.top, 0, bars.bottom)
                } else @Suppress("DEPRECATION") v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                insets
            }
        })
    }

    /** Label on the left, coloured dot + value on the right. */
    private fun statusRow(label: String, onClick: (() -> Unit)?, dot: Boolean = true,
                          bind: (View, TextView) -> Unit) = LinearLayout(this).apply {
        val px = ui::px
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(16f), px(14f), px(14f), px(14f))
        if (onClick != null) { background = ui.pressable(android.graphics.Color.TRANSPARENT, 16f); setOnClickListener { onClick() } }
        addView(ui.text(label, 15f, TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
        val d = ui.dot(MUTED).apply { visibility = if (dot) View.VISIBLE else View.GONE }
        val v = ui.text("", 14f, SUB, MEDIUM)
        addView(d); addView(v)
        if (onClick != null) addView(ui.text("›", 20f, MUTED).apply { setPadding(px(10f), 0, 0, 0) })
        bind(d, v)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val tapOn = TapService.instance != null
        permValue.text = if (tapOn) "On" else "Off"
        permDot.background = ui.rounded(if (tapOn) GOOD else BAD, 4f)
        val m = MacroService.instance
        macroValue.text = when { m == null -> "Stopped"; m.paused -> "Paused"; else -> "Running" }
        macroDot.background = ui.rounded(when { m == null -> MUTED; m.paused -> Ui.WARN; else -> GOOD }, 4f)
        configValue.text = Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG
        paintOverlaySwitch(TapService.instance?.overlayShowing == true)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

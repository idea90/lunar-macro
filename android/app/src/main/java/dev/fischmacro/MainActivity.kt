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
 * Home screen, "night sky" style (user's redesign, 2026-12-10, second version): header with tagline, a floating-bar
 * card (switch + status, then the config and cast mode in use), two cast-option tiles, a More list, a fold-out how-to
 * and the Discord card.
 */
class MainActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var paintMain: (Boolean) -> Unit
    private lateinit var configText: TextView
    private lateinit var castText: TextView
    private lateinit var tapPill: TextView
    private lateinit var appraiseRow: LinearLayout
    private lateinit var mainCard: LinearLayout
    private lateinit var stateText: TextView
    private lateinit var discordHolder: FrameLayout
    private val main = Handler(Looper.getMainLooper())
    private val YELLOW = android.graphics.Color.rgb(232, 197, 71)       // the moon, the help icon, the DEBUG badge
    private val DISCORD = android.graphics.Color.rgb(88, 101, 242)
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

            // ---- header: logo, name (+ DEBUG badge), tagline, light/dark toggle
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.logo) },
                    LinearLayout.LayoutParams(px(48f), px(48f)).apply { marginEnd = px(12f) })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        addView(ui.text("Lunar Macro", 23f, TEXT, BOLD).apply { letterSpacing = -0.01f })
                        if (Ui.debugBuild) addView(ui.text("DEBUG", 10f, YELLOW, BOLD).apply {
                            letterSpacing = 0.06f; background = ui.rounded(0x33E8C547, 8f)
                            setPadding(px(7f), px(2f), px(7f), px(2f))
                        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = px(8f) })
                    })
                    addView(ui.text("Your best macro for your phone", 13f, SUB))
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.iconButton(if (Ui.dark) R.drawable.ic_sun else R.drawable.ic_moon) {
                    Ui.setThemeMode(this@MainActivity, if (Ui.dark) "light" else "dark")
                    recreate()
                }, LinearLayout.LayoutParams(px(40f), px(40f)))
            })

            // ---- floating bar: icon, title + status, switch; under a line, the config and cast mode in use
            mainCard = ui.card().apply {
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(14f), px(14f), px(14f), px(14f))
                    background = ui.pressable(android.graphics.Color.TRANSPARENT, 20f)
                    setOnClickListener { onMainButton() }
                    addView(ui.icon(R.drawable.ic_bar, TEXT).apply {
                        setPadding(px(8f), px(8f), px(8f), px(8f)); background = ui.rounded(Ui.FIELD, 12f)
                    }, LinearLayout.LayoutParams(px(36f), px(36f)).apply { marginEnd = px(12f) })
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text("Floating bar", 16.5f, TEXT, MEDIUM))
                        stateText = ui.text("", 13f, SUB); addView(stateText)
                    }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(10f) })
                    val (sw, paint) = ui.switch { onMainSwitch() }
                    paintMain = paint
                    addView(sw)
                })
                addView(View(this@MainActivity).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(MATCH, maxOf(1, px(0.7f))))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(px(16f), px(12f), px(16f), px(14f))
                    fun cell(label: String) = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ui.text(label, 12.5f, SUB))
                        addView(ui.text("", 14.5f, TEXT, MEDIUM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    }
                    val c1 = cell("Config"); val c2 = cell("Cast")
                    configText = c1.getChildAt(1) as TextView; castText = c2.getChildAt(1) as TextView
                    addView(c1, LinearLayout.LayoutParams(0, WRAP, 1f)); addView(c2, LinearLayout.LayoutParams(0, WRAP, 1f))
                })
            }
            addView(mainCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(20f) })

            // ---- cast options: two tiles side by side
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(toggleTile(R.drawable.ic_sparkles, "Auto-pick config", "Reads the rod name in your hotbar before each cast",
                    { Settings.autoConfig(this@MainActivity) }) { Settings.setAutoConfig(this@MainActivity, it) },
                    LinearLayout.LayoutParams(0, MATCH, 1f).apply { marginEnd = px(6f) })
                addView(toggleTile(R.drawable.ic_bolt, "Quick cast", "Short 0.3 s hold, faster casts. Off = Perfect cast",
                    { Settings.quickCast(this@MainActivity) }) { Settings.setQuickCast(this@MainActivity, it) },
                    LinearLayout.LayoutParams(0, MATCH, 1f).apply { marginStart = px(6f) })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14f) })

            // ---- more
            addView(ui.card().apply {
                with(ui) {
                    addRow(optionRow(R.drawable.ic_sliders, "Settings", "Configs, rods and fine-tuning") {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }.apply { addView(ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)) })
                    tapPill = ui.text("", 12f, GOOD, MEDIUM).apply { setPadding(px(10f), px(3f), px(10f), px(3f)) }
                    addRow(optionRow(R.drawable.ic_tap, "Tap permission", "Accessibility → Lunar Macro") {
                        startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
                    }.apply { addView(tapPill) })
                    appraiseRow = optionRow(R.drawable.ic_sparkles, "Auto appraise", "") {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, 3))
                    }
                        .apply { addView(ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)) }
                    addRow(appraiseRow)
                    addRow(optionRow(R.drawable.ic_share, "Export log", "Share recent activity to report a problem") {
                        runCatching { LogBook.export(this@MainActivity) }
                            .onSuccess { toast("Saved to $it") }.onFailure { toast("Couldn't export the log: ${it.message}") }
                    }.apply { addView(ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)) })
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14f) })

            // ---- how to use (folds out)
            addView(ui.card().apply {
                val steps = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
                val chevron = ui.icon(R.drawable.ic_chevron_down, MUTED, 18f)
                addView(optionRow(R.drawable.ic_help, "How to use", "4 quick steps") {
                    val open = steps.visibility != View.VISIBLE
                    steps.visibility = if (open) View.VISIBLE else View.GONE
                    chevron.animate().rotation(if (open) 180f else 0f).setDuration(180).start()
                }.apply {
                    (getChildAt(0) as ImageView).apply { setColorFilter(YELLOW); background = ui.rounded(0x26E8C547, 12f) }
                    addView(chevron)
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
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14f) })

            // ---- Discord account
            discordHolder = FrameLayout(this@MainActivity)
            addView(discordHolder, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14f) })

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

    /** Small spaced caps label, e.g. "FLOATING BAR". */
    private fun caption(t: String) = ui.text(t.uppercase(), 11.5f, SUB, MEDIUM).apply { letterSpacing = 0.1f }

    /** Cast option tile: icon bubble + switch on top, title and one line under it; the whole tile toggles. */
    private fun toggleTile(icon: Int, title: String, sub: String, get: () -> Boolean, set: (Boolean) -> Unit) = ui.card().apply {
        val px = ui::px
        setPadding(px(14f), px(14f), px(14f), px(16f))
        lateinit var paint: (Boolean) -> Unit
        val (sw, p) = ui.switch { val on = !get(); set(on); paint(on); refresh() }
        paint = p; p(get())
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ui.icon(icon, TEXT).apply {
                setPadding(px(8f), px(8f), px(8f), px(8f)); background = ui.rounded(Ui.FIELD, 12f)
            }, LinearLayout.LayoutParams(px(36f), px(36f)))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(sw)
        })
        addView(ui.text(title, 15.5f, TEXT, MEDIUM).apply { setPadding(0, px(12f), 0, px(2f)) })
        addView(ui.text(sub, 12.5f, SUB))
        setOnClickListener { sw.performClick() }
    }

    /** Tapping the floating bar row: allow the screen share if that's what's missing, else switch the bar. */
    private fun onMainButton() {
        val svc = TapService.instance
        if (svc == null) { toast("Turn on the tap permission first"); startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)); return }
        if (svc.overlayShowing && MacroService.instance == null) allowShare() else onMainSwitch()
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

    override fun onResume() { super.onResume(); paintDiscord(); main.post(ticker) }

    /** The Discord card: avatar, name and @username with "Sign out", or "Sign in with Discord". */
    private fun paintDiscord() {
        val px = ui::px
        val u = DiscordLogin.user(this)
        discordHolder.removeAllViews()
        val card = ui.card().apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14f), px(12f), px(12f), px(12f))
        }
        val bmp = DiscordLogin.avatarFile(this).takeIf { u != null && it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
        card.addView(when {
            bmp != null -> ImageView(this).apply {
                setImageBitmap(bmp)
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
                }
                clipToOutline = true
            }
            u != null -> ui.text(u.name.take(1).uppercase(), 17f, android.graphics.Color.WHITE, BOLD).apply {
                gravity = Gravity.CENTER; background = ui.rounded(DISCORD, 22f)
            }
            else -> ui.icon(R.drawable.ic_user, TEXT).apply {
                setPadding(px(11f), px(11f), px(11f), px(11f)); background = ui.rounded(Ui.FIELD, 22f)
            }
        }, LinearLayout.LayoutParams(px(44f), px(44f)).apply { marginEnd = px(12f) })
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(u?.name ?: "Discord", 16f, TEXT, BOLD).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(ui.text(u?.let { "@${it.username}" } ?: "Sign in to show your account", 13f, SUB).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(10f) })
        card.addView(ui.text(if (u == null) "Sign in" else "Sign out", 14f, TEXT, MEDIUM).apply {
            setPadding(px(16f), px(10f), px(16f), px(10f))
            background = ui.pressable(android.graphics.Color.TRANSPARENT, 14f, Ui.STROKE)
            setOnClickListener {
                if (u == null) runCatching { DiscordLogin.start(this@MainActivity) }.onFailure { toast("No browser to open Discord") }
                else android.app.AlertDialog.Builder(this@MainActivity).setMessage("Sign out of Discord?")
                    .setPositiveButton("Sign out") { _, _ -> DiscordLogin.signOut(this@MainActivity); paintDiscord() }
                    .setNegativeButton("Cancel", null).show()
            }
        })
        discordHolder.addView(card)
    }

    override fun onPause() { main.removeCallbacks(ticker); super.onPause() }

    private fun refresh() {
        val tapOn = TapService.instance != null
        val overlayOn = TapService.instance?.overlayShowing == true
        val m = MacroService.instance
        val config = Settings.activeProfile(this) ?: Settings.DEFAULT_CONFIG
        paintMain(overlayOn)
        stateText.text = when {
            !tapOn -> "Turn on the tap permission first"
            !overlayOn -> "Off"
            m == null -> "On · tap to allow screen share"
            m.armed -> "Ready · open Fisch and tap ▶"
            m.paused -> "Paused"
            else -> "Fishing" + (SessionStats.short()?.let { " · $it" } ?: "")
        }
        stateText.setTextColor(when { !tapOn -> BAD; overlayOn && m == null -> Ui.WARN; m != null && !m.paused -> GOOD; else -> SUB })
        configText.text = if (Settings.autoConfig(this)) (if (m != null) "Auto · $config" else "Auto from rod") else config
        castText.text = if (Settings.quickCast(this)) "Quick · 0.3 s" else "Perfect cast"
        val ap = Appraise.load(this)
        ((appraiseRow.getChildAt(1) as LinearLayout).getChildAt(1) as TextView).text =
            if (ap.on) "On · stops on " + ap.wanted.joinToString(", ").ifEmpty { "nothing set" }
            else "Off · re-roll a fish until it gets the mutation you want"
        if (ap.on) castText.text = "Appraise mode"
        tapPill.text = if (tapOn) "On" else "Off"
        tapPill.setTextColor(if (tapOn) GOOD else BAD)
        tapPill.background = ui.rounded((if (tapOn) GOOD else BAD) and 0x00FFFFFF or 0x2E000000, 11f)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

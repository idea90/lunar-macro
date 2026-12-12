package dev.fischmacro

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.fischmacro.Ui.Companion.ACCENT
import dev.fischmacro.Ui.Companion.ACCENT_SOFT
import dev.fischmacro.Ui.Companion.BAD
import dev.fischmacro.Ui.Companion.BG
import dev.fischmacro.Ui.Companion.BOLD
import dev.fischmacro.Ui.Companion.CARD
import dev.fischmacro.Ui.Companion.FIELD
import dev.fischmacro.Ui.Companion.GOOD
import dev.fischmacro.Ui.Companion.LINE
import dev.fischmacro.Ui.Companion.MATCH
import dev.fischmacro.Ui.Companion.MEDIUM
import dev.fischmacro.Ui.Companion.MUTED
import dev.fischmacro.Ui.Companion.SUB
import dev.fischmacro.Ui.Companion.TEXT
import dev.fischmacro.Ui.Companion.WRAP

/**
 * The settings UI, shared by the in-game ⚙ panel and the app's Settings screen.
 *
 *  header (title, active config, close)
 *  [ Configs | Basics | Advanced ]   segmented tabs
 *  scrolling page of grouped white cards
 *  footer: unsaved-changes status, Reset, Save
 */
object SettingsForm {


    /** [startTab]: 0 Configs, 1 Basics, 2 Advanced, 3 Appraise. */
    fun build(ctx: Context, onClose: (() -> Unit)?, startTab: Int = 1): View = Builder(ctx, onClose, startTab).root

    private class Builder(val ctx: Context, val onClose: (() -> Unit)?, val startTab: Int) {
        // Declared before init{} - Kotlin initialises properties in order.
        val ui = Ui(ctx)
        fun px(v: Float) = ui.px(v)
        val inputs = LinkedHashMap<String, EditText>()
        var baseline: Map<String, String> = emptyMap()
        val pages = ArrayList<View>()
        val content = FrameLayout(ctx)
        val minigameCache = HashMap<String, String>()
        var pendingDelete: String? = null
        lateinit var tabs: Ui.Segmented
        lateinit var subtitle: TextView
        lateinit var dirtyLabel: TextView
        lateinit var dirtyDot: View
        lateinit var saveBtn: TextView
        lateinit var profileList: LinearLayout
        lateinit var quickConfigs: LinearLayout
        lateinit var searchInput: EditText
        lateinit var nameInput: EditText
        lateinit var countLabel: TextView
        /** Re-checks which rod-only rows show on Advanced (after a config loads or the minigame changes). */
        var refreshExtras: () -> Unit = {}

        val root: View
        /** The config whose values the inputs show; Save/Reset go to this one. */
        var formConfig: String = Settings.DEFAULT_CONFIG

        init {
            Settings.load(ctx)
            formConfig = active()
            root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = ui.page(22f)
                clipToOutline = true
                addView(header())
                tabs = ui.segmented(listOf("Configs", "Basics", "Advanced", "Appraise"), fill = true) { selectPage(it) }
                addView(tabs.view, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(4f)) })
                addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
                addView(footer())
            }
            pages += page { configsPage(this) }
            pages += page { basicsPage(this) }
            pages += page { advancedPage(this) }
            pages += page { appraisePage(this) }
            pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
            selectPage(startTab.coerceIn(0, 3))
            resetBaseline()
            refreshConfigs()
        }

        // ------------------------------------------------------------ chrome

        fun header() = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(20f), px(14f), px(14f), px(10f))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(ui.text("Settings", 20f, TEXT, BOLD))
                subtitle = ui.text("", 12.5f, SUB).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, px(1f), 0, 0)
                }
                addView(subtitle)
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            // In-game panel only: hide the floating buttons.
            TapService.instance?.takeIf { onClose != null && it.overlayShowing }?.let { svc ->
                addView(ui.iconButton(R.drawable.ic_eye_off) { svc.setOverlayVisible(false) }, iconParams())
            }
            if (onClose != null) addView(ui.iconButton(R.drawable.ic_close) { onClose.invoke() }, iconParams())
        }

        fun iconParams() = LinearLayout.LayoutParams(px(36f), px(36f)).apply { marginStart = px(8f) }

        fun footer() = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CARD)
            addView(View(ctx).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(MATCH, maxOf(1, px(0.7f))))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(18f), px(10f), px(14f), px(10f))
                dirtyDot = ui.dot(MUTED)
                addView(dirtyDot)
                dirtyLabel = ui.text("", 12.5f, SUB).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
                addView(dirtyLabel, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.button("Reset", Ui.Style.GHOST) {
                    val name = formConfig
                    Settings.resetToDefaults(ctx, name)
                    reloadInputs()
                    toast("\"$name\" reset to its default values")
                })
                saveBtn = ui.button("Save", Ui.Style.FILLED) {
                    val name = formConfig
                    val err = Settings.save(ctx, currentValues(), name)
                    if (err == null) resetBaseline()
                    toast(err ?: "Saved to \"$name\" - applies on the next cast")
                }
                addView(saveBtn, LinearLayout.LayoutParams(px(104f), WRAP).apply { marginStart = px(6f) })
            })
        }

        fun selectPage(i: Int) {
            tabs.select(i)
            pages.forEachIndexed { j, p -> p.visibility = if (i == j) View.VISIBLE else View.GONE }
        }

        fun page(build: LinearLayout.() -> Unit) = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(16f), px(2f), px(16f), px(18f))
                build()
            })
        }

        // ------------------------------------------------------------ pages

        fun basicsPage(p: LinearLayout) {
            p.addView(ui.groupHeader("Rod config"))
            quickConfigs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            p.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(quickConfigs)
            })
            p.addView(ui.groupHeader("Basic options"))
            val onlyRows = ArrayList<Pair<String, List<View>>>()   // minigame -> its row (+ divider)
            p.addView(ui.card().apply {
                Settings.fields.filter { it.basic }.forEach { f ->
                    val before = childCount
                    with(ui) { addRow(fieldRow(f)) }
                    Settings.onlyFor[f.key]?.let { game -> onlyRows += game to (before until childCount).map { getChildAt(it) } }
                }
            })
            // Mode options for one minigame (Lullaby mode, Stellarwave puzzle) only show for that minigame.
            fun showOnly() {
                val game = inputs["minigame"]?.text?.toString()
                onlyRows.forEach { (g, views) -> views.forEach { it.visibility = if (g == game) View.VISIBLE else View.GONE } }
            }
            inputs["minigame"]?.let { watch(it) { showOnly() } }
            showOnly()
            p.addView(ui.text("Switching config changes every setting at once. Edits apply on the next cast after you press Save.",
                12f, MUTED).apply { setPadding(px(6f), px(10f), px(6f), 0) })
        }

        fun advancedPage(p: LinearLayout) {
            p.addView(ui.text("Fine-tuning for this config. Positions are fractions of the screen (0 = left/top, 1 = right/bottom).",
                12f, MUTED).apply { setPadding(px(6f), px(10f), px(6f), px(4f)) })
            val rest = Settings.fields.filter { !it.basic }
            // General: the few numbers worth touching.
            p.addView(ui.groupHeader("General"))
            p.addView(ui.card().apply {
                rest.filter { it.key in Settings.generalKeys }.forEach { with(ui) { addRow(fieldRow(it)) } }
            })
            // This rod: only the special options the current config uses (Record check, Parry, Zones...).
            p.addView(ui.groupHeader("This rod"))
            val rows = ArrayList<Triple<String, View, View>>()   // key, divider, row
            var showAll = false
            val none = ui.text("Nothing extra for this rod.", 13f, MUTED).apply { setPadding(px(16f), px(12f), px(16f), px(12f)) }
            val toggle = ui.text("", 13f, SUB, MEDIUM).apply {
                setPadding(px(16f), px(12f), px(16f), px(12f))
                background = ui.pressable(Color.TRANSPARENT, 16f)
            }
            p.addView(ui.card().apply {
                addView(none)
                rest.filter { it.key in Settings.rodExtras }.forEach { f ->
                    val line = View(ctx).apply { setBackgroundColor(LINE) }
                    addView(line, LinearLayout.LayoutParams(MATCH, maxOf(1, px(0.7f))).apply { marginStart = px(16f) })
                    val row = fieldRow(f); addView(row)
                    rows += Triple(f.key, line, row)
                }
                addView(View(ctx).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(MATCH, maxOf(1, px(0.7f))))
                addView(toggle)
            })
            refreshExtras = {
                val v = currentValues()
                var first = true
                for ((k, line, row) in rows) {
                    val show = showAll || Settings.rodExtras[k]!!(v)
                    row.visibility = if (show) View.VISIBLE else View.GONE
                    line.visibility = if (show && !first) View.VISIBLE else View.GONE
                    if (show) first = false
                }
                none.visibility = if (first) View.VISIBLE else View.GONE
                toggle.text = if (showAll) "Show only this rod's options" else "Show other rods' options"
            }
            toggle.setOnClickListener { showAll = !showAll; refreshExtras() }
            inputs["minigame"]?.let { watch(it) { refreshExtras() } }
            refreshExtras()
            // Everything else: screen positions, colours and bar physics, folded away.
            val expert = rest.filter { it.key !in Settings.generalKeys && it.key !in Settings.rodExtras }
            p.addView(expandable("Expert", "Screen positions, colours, bar physics", expert.size) { body ->
                for (section in expert.map { it.section }.distinct()) {
                    body.addView(ui.groupHeader(section).apply { setPadding(px(16f), px(14f), px(16f), px(2f)) })
                    expert.filter { it.section == section }.forEach { with(ui) { body.addRow(fieldRow(it)) } }
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(16f) })
        }

        /**
         * Auto appraise (Appraise.kt): app-wide, not part of a config, so it saves as you change it (Save/Reset below
         * are for configs). The mutation list is the wiki's appraisable one, refreshed at most once a day.
         */
        fun appraisePage(p: LinearLayout) {
            var prefs = Appraise.load(ctx)
            fun save(v: Appraise.Prefs) { prefs = v; Appraise.save(ctx, v) }
            p.addView(ui.text("Stand at the Appraiser in Moosewood holding the fish and talk to her once, then tap ▶. " +
                "It re-rolls the fish until it gets a mutation you pick (or Shiny/Sparkling), then pauses. Each try costs 30% of the fish's value.",
                12f, MUTED).apply { setPadding(px(6f), px(10f), px(6f), px(4f)) })
            fun toggle(title: String, sub: String, get: () -> Boolean, set: (Boolean) -> Unit) = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16f), px(12f), px(14f), px(12f))
                lateinit var paint: (Boolean) -> Unit
                val (sw, pt) = ui.switch { val on = !get(); set(on); paint(on) }
                paint = pt; pt(get())
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text(title, 14.5f, TEXT)); addView(ui.text(sub, 12f, MUTED).apply { setPadding(0, px(2f), 0, 0) })
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(12f) })
                addView(sw)
                setOnClickListener { sw.performClick() }
            }
            /** A limit: a number, or ∞ (empty / 0 = no limit; the ∞ button clears it). */
            fun number(title: String, sub: String, value: Long, set: (Long) -> Unit) = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16f), px(12f), px(14f), px(12f))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text(title, 14.5f, TEXT)); addView(ui.text(sub, 12f, MUTED).apply { setPadding(0, px(2f), 0, 0) })
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(10f) })
                val e = input("∞").apply {
                    setText(if (value > 0) value.toString() else ""); inputType = InputType.TYPE_CLASS_NUMBER
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                }
                watch(e) { set(e.text.toString().toLongOrNull() ?: 0L) }
                addView(e, LinearLayout.LayoutParams(px(104f), WRAP))
                addView(ui.text("∞", 17f, SUB, MEDIUM).apply {
                    gravity = Gravity.CENTER; background = ui.pressable(FIELD, 10f)
                    setOnClickListener { e.setText("") }
                }, LinearLayout.LayoutParams(px(38f), px(38f)).apply { marginStart = px(6f) })
            }
            p.addView(ui.groupHeader("Auto appraise"))
            p.addView(ui.card().apply {
                with(ui) {
                    addRow(toggle("Auto appraise", "On: ▶ appraises the fish in hand instead of fishing", { prefs.on }) {
                        save(Appraise.Prefs(it, prefs.wanted, false, prefs.maxTries, prefs.maxSpend)) })
                    addRow(number("Max tries", "Stops after this many · empty = no limit", prefs.maxTries.toLong()) {
                        save(Appraise.Prefs(prefs.on, prefs.wanted, false, it.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), prefs.maxSpend)) })
                    addRow(number("Max C$ to spend", "From the price in her question · empty = no limit", prefs.maxSpend) {
                        save(Appraise.Prefs(prefs.on, prefs.wanted, false, prefs.maxTries, it.coerceAtLeast(0))) })
                }
            })
            // money summary: the last run and all time
            p.addView(ui.groupHeader("Money spent"))
            val sumLast = ui.text("", 14.5f, TEXT); val sumTotal = ui.text("", 14.5f, TEXT)
            fun paintSummary() {
                val m = Appraise.summary(ctx)
                sumLast.text = "Last run: ${m.lastTries} tries · ${Appraise.money(m.lastSpent)}" +
                    (if (m.lastResult.isNotEmpty()) "\n${m.lastResult}" else "")
                sumTotal.text = "All time: ${m.totalTries} tries · ${Appraise.money(m.totalSpent)}" +
                    (if (m.totalTries > 0) " (avg ${Appraise.money(m.totalSpent / m.totalTries)})" else "")
            }
            paintSummary()
            p.addView(ui.card().apply {
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(px(16f), px(12f), px(14f), px(12f))
                    addView(sumLast); addView(sumTotal.apply { setPadding(0, px(6f), 0, 0) })
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10f), 0, 0)
                        addView(ui.text("Refresh", 13f, SUB, MEDIUM).apply {
                            setPadding(px(12f), px(6f), px(12f), px(6f)); background = ui.pressable(FIELD, 10f)
                            setOnClickListener { paintSummary() }
                        })
                        addView(ui.text("Reset totals", 13f, SUB, MEDIUM).apply {
                            setPadding(px(12f), px(6f), px(12f), px(6f)); background = ui.pressable(FIELD, 10f)
                            setOnClickListener { Appraise.resetTotals(ctx); paintSummary() }
                        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = px(8f) })
                    })
                })
            })
            fun pick(name: String, on: Boolean) =
                save(Appraise.Prefs(prefs.on, if (on) prefs.wanted + name else prefs.wanted - name, false, prefs.maxTries, prefs.maxSpend))
            // Attributes: stack on top of any mutation, so they're separate switches
            p.addView(ui.groupHeader("Stop on these attributes"))
            p.addView(ui.card().apply {
                for (a in Appraise.ATTRIBUTES) {
                    val x = "%.2f".format(a.mult).trimEnd('0').trimEnd('.')
                    val sub = if (a.name == "Alpha") "Stacks with a mutation" else "Stacks with a mutation · can't be lost by appraising"
                    with(ui) { addRow(toggle("${a.name}  ×$x", sub, { a.name in prefs.wanted }) { pick(a.name, it) }) }
                }
            })
            p.addView(ui.groupHeader("Stop on these mutations"))
            // Permanent = can roll any time; Limited = event mutations, only during their event
            var limited = false
            val list = ui.card()
            fun fill() {
                list.removeAllViews()
                for (m in Appraise.mutations(ctx).filter { it.event == limited && Appraise.ATTRIBUTES.none { a -> a.name == it.name } }) {
                    val x = "%.2f".format(m.mult).trimEnd('0').trimEnd('.')
                    val odds = m.chance?.let { c -> "%s%% per try (about 1 in %,d)".format("%.3f".format(c).trimEnd('0').trimEnd('.'), Math.round(100 / c)) }
                    val sub = if (m.event) "Only during its event" else odds ?: "Can roll any time"
                    with(ui) { list.addRow(toggle("${m.name}  ×$x", sub, { m.name in prefs.wanted }) { on ->
                        pick(m.name, on)
                    }) }
                }
            }
            val kinds = ui.segmented(listOf("Permanent", "Limited"), fill = true) { limited = it == 1; fill() }
            kinds.select(0)
            p.addView(kinds.view, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = px(8f) })
            fill()
            p.addView(list)
            p.addView(ui.text("Only mutations the Appraiser can give (from the Fisch wiki).", 12f, MUTED)
                .apply { setPadding(px(6f), px(10f), px(6f), 0) })
            if (Appraise.stale(ctx)) Thread {
                val n = Appraise.refreshFromWiki(ctx)
                list.post { if (n != null) { fill(); toast("Mutation list updated from the wiki ($n)") } }
            }.start()
        }

        /** Card whose header row shows title, summary and count; tap to unfold its settings. */
        fun expandable(title: String, about: String, count: Int, fill: (LinearLayout) -> Unit) = ui.card().apply {
            val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val chevron = ui.icon(R.drawable.ic_chevron_right, MUTED, 18f)
            val line = View(ctx).apply { setBackgroundColor(LINE); visibility = View.GONE }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16f), px(12f), px(16f), px(12f))
                background = ui.pressable(Color.TRANSPARENT, 16f)
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text(title, 15.5f, TEXT, MEDIUM))
                    addView(ui.text(about, 12f, MUTED).apply { setPadding(0, px(1f), 0, 0) })
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.text("$count", 12f, SUB, MEDIUM).apply {
                    background = ui.rounded(FIELD, 10f)
                    setPadding(px(8f), px(2f), px(8f), px(2f))
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = px(10f) })
                addView(chevron)
                setOnClickListener {
                    val open = body.visibility != View.VISIBLE
                    body.visibility = if (open) View.VISIBLE else View.GONE
                    line.visibility = body.visibility
                    chevron.animate().rotation(if (open) 90f else 0f).setDuration(150).start()
                }
            })
            addView(line, LinearLayout.LayoutParams(MATCH, maxOf(1, px(0.7f))))
            fill(body)
            addView(body)
        }

        fun configsPage(p: LinearLayout) {
            // search
            searchInput = input("⌕  Search configs")
            watch(searchInput) { refreshConfigs() }
            p.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(10f), 0, 0)
                addView(searchInput, LinearLayout.LayoutParams(0, WRAP, 1f))
                countLabel = ui.text("", 12f, MUTED).apply { setPadding(px(12f), 0, px(4f), 0) }
                addView(countLabel)
            })

            p.addView(ui.groupHeader("Your configs"))
            profileList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            p.addView(profileList)

            p.addView(ui.groupHeader("New config"))
            p.addView(ui.card().apply {
                nameInput = input("Name, e.g. Tryhard").apply { background = null }
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(4f), px(6f), px(8f), px(6f))
                    addView(nameInput, LinearLayout.LayoutParams(0, WRAP, 1f))
                    addView(ui.button("Create", Ui.Style.FILLED) {
                        val n = nameInput.text.toString()
                        val err = Settings.saveProfile(ctx, n, currentValues())
                        if (err == null) { nameInput.setText(""); resetBaseline(); minigameCache.clear() }
                        toast(err ?: "Created \"${Settings.cleanName(n)}\" from the current settings")
                        refreshConfigs()
                    }.apply { setPadding(px(16f), px(8f), px(16f), px(8f)) })
                })
            })
            p.addView(ui.text("A new config copies every current setting. Tap a config to switch to it.",
                12f, MUTED).apply { setPadding(px(6f), px(10f), px(6f), 0) })
        }

        fun refreshConfigs() {
            val active = active()
            subtitle.text = "Config · $active"
            val all = Settings.profileNames(ctx)  // most recently used first
            val ordered = listOf(active).filter { it in all } + all.filter { it != active }

            // Quick switcher chips on Basics
            if (::quickConfigs.isInitialized) {
                quickConfigs.removeAllViews()
                ordered.take(12).forEach { name ->
                    val on = name == active
                    quickConfigs.addView(ui.text(name, 13f, if (on) Ui.ON_ACCENT else TEXT, MEDIUM).apply {
                        setPadding(px(14f), px(8f), px(14f), px(8f))
                        background = if (on) ui.pressable(ACCENT, 18f) else ui.pressable(CARD, 18f, Ui.STROKE)
                        setOnClickListener { if (!on) switchTo(name) }
                    }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = px(8f) })
                }
                if (all.size > 12) quickConfigs.addView(ui.text("All ›", 13f, SUB, MEDIUM).apply {
                    setPadding(px(10f), px(8f), px(10f), px(8f))
                    setOnClickListener { selectPage(0) }
                })
            }

            if (!::profileList.isInitialized) return
            profileList.removeAllViews()
            val q = searchInput.text.toString().trim()
            val shown = ordered.filter { q.isEmpty() || it.contains(q, ignoreCase = true) }
            countLabel.text = if (q.isEmpty()) "${all.size}" else "${shown.size} / ${all.size}"
            if (shown.isEmpty()) profileList.addView(ui.text(
                if (all.isEmpty()) "No configs yet" else "Nothing matches \"$q\"", 13f, MUTED).apply {
                setPadding(px(16f), px(16f), px(16f), px(16f))
            })
            // gallery: 2 cards per row
            shown.take(200).chunked(2).forEachIndexed { i, pair ->
                profileList.addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    pair.forEachIndexed { j, name ->
                        addView(configCard(name, name == active), LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (j == 0) marginEnd = px(10f) })
                    }
                    if (pair.size == 1) addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { if (i > 0) topMargin = px(10f) })
            }
        }

        /** Gallery card: the rod's minigame tile on top (3:1, full width), name + minigame below. */
        fun configCard(name: String, isActive: Boolean) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.pressable(CARD, 16f)
            // the edge is drawn on top so the tile can't cover it; active = 2 px silver outline
            foreground = ui.rounded(Color.TRANSPARENT, 16f).apply { setStroke(px(if (isActive) 2f else 1f), if (isActive) ACCENT else Ui.STROKE) }
            clipToOutline = true
            setOnClickListener { if (!isActive) switchTo(name) }
            // The tile: res/drawable-nodpi/rod_<config name>.webp, crops of the user's own screenshots (sources in
            // art/tiles/); configs without one (custom ones) get their first letter.
            val preview = ctx.resources.getIdentifier("rod_" + name.lowercase().replace("'", "").replace(Regex("[^a-z0-9]+"), "_").trim('_'),
                "drawable", ctx.packageName)
            val tile: View = if (preview != 0) object : android.widget.ImageView(ctx) {
                override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, h); setMeasuredDimension(measuredWidth, measuredWidth / 3) }
            }.apply { setImageResource(preview); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
            else object : TextView(ctx) {
                override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, h); setMeasuredDimension(measuredWidth, measuredWidth / 3) }
            }.apply {
                text = name.take(1).uppercase(); textSize = 20f; setTextColor(SUB); typeface = MEDIUM
                gravity = Gravity.CENTER; setBackgroundColor(FIELD)
            }
            val experimental = Settings.isExperimental(name)
            if (experimental) {
                // A clear amber badge on the picture: this rod's special handling isn't settled yet.
                addView(FrameLayout(ctx).apply {
                    addView(tile, FrameLayout.LayoutParams(MATCH, WRAP))
                    addView(ui.text("EXPERIMENTAL", 10f, Color.rgb(40, 28, 6), BOLD).apply {
                        letterSpacing = 0.06f
                        setPadding(px(7f), px(3f), px(7f), px(3f))
                        background = ui.rounded(Ui.WARN, 8f)
                    }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(px(6f), px(6f), 0, 0) })
                }, LinearLayout.LayoutParams(MATCH, WRAP))
            } else addView(tile, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(11f), px(8f), px(4f), px(9f))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text(name, 14f, TEXT, MEDIUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    val mg = minigameCache.getOrPut(name) { Settings.configMinigame(ctx, name) }
                    val tag = if (isActive) (if (experimental) "Active · Experimental" else "Active")
                        else listOfNotNull(mg, if (Settings.isDefaultConfig(name)) "Built-in" else null,
                            if (experimental) "Experimental" else null).joinToString(" · ")
                    addView(ui.text(tag, 11.5f, if (isActive) GOOD else if (experimental) Ui.WARN else MUTED,
                        if (isActive || experimental) MEDIUM else Typeface.DEFAULT).apply {
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (!isActive && !Settings.isDefaultConfig(name)) {
                    val confirming = pendingDelete == name
                    addView(ui.text(if (confirming) "Delete?" else "", 12f, Color.WHITE, MEDIUM).apply {
                        gravity = Gravity.CENTER
                        if (!confirming) setCompoundDrawablesRelative(
                            ui.tinted(R.drawable.ic_close, MUTED).apply { setBounds(0, 0, px(15f), px(15f)) }, null, null, null)
                        background = if (confirming) ui.pressable(BAD, 12f) else ui.pressable(Color.TRANSPARENT, 12f)
                        setPadding(px(8f), px(6f), px(8f), px(6f))
                        setOnClickListener {
                            if (!confirming) pendingDelete = name
                            else { Settings.deleteProfile(ctx, name); pendingDelete = null; minigameCache.remove(name); toast("Deleted \"$name\"") }
                            refreshConfigs()
                        }
                    })
                }
            })
        }

        fun switchTo(name: String) {
            val err = Settings.loadProfile(ctx, name)
            if (err == null) { reloadInputs(); pendingDelete = null }
            toast(err ?: "Switched to \"$name\"")
            refreshConfigs()
        }

        // ------------------------------------------------------------ setting rows

        fun labels(f: Settings.Field) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.text(f.label, 14.5f, TEXT))
            if (f.help.isNotEmpty()) addView(ui.text(f.help, 12f, MUTED).apply { setPadding(0, px(2f), 0, 0) })
        }

        fun fieldRow(f: Settings.Field): View {
            if (f.kind == Settings.Kind.CHOICE) {
                val isSwitch = f.options.size == 2 && f.options[0].first == "off" && f.options[1].first == "on"
                return if (isSwitch) switchRow(f) else choiceRow(f)
            }
            val input = EditText(ctx).apply {
                setText(Settings.text(f.key))
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_DONE
                textSize = 14f; setTextColor(TEXT); typeface = MEDIUM
                gravity = if (f.kind == Settings.Kind.TEXT) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.END or Gravity.CENTER_VERTICAL
                background = ui.rounded(FIELD, 10f)
                setPadding(px(12f), px(8f), px(12f), px(8f))
                inputType = when (f.kind) {
                    Settings.Kind.DECIMAL -> InputType.TYPE_CLASS_NUMBER or
                        InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                    Settings.Kind.NUMBER -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED   // e.g. rhythm timing -50
                    else -> InputType.TYPE_CLASS_TEXT
                }
            }
            register(f.key, input)
            return LinearLayout(ctx).apply {
                setPadding(px(16f), px(12f), px(14f), px(12f))
                if (f.kind == Settings.Kind.TEXT) {
                    orientation = LinearLayout.VERTICAL
                    addView(labels(f))
                    addView(input, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8f) })
                } else {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(labels(f), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(12f) })
                    addView(input, LinearLayout.LayoutParams(px(92f), WRAP))
                }
            }
        }

        /** Off/On choices become a switch. The value lives in a hidden EditText so Save/Load/Reset work the same. */
        fun switchRow(f: Settings.Field): View {
            val value = EditText(ctx).apply { setText(Settings.text(f.key)) }
            val onValue = f.options[1].first; val offValue = f.options[0].first
            val (sw, paint) = ui.switch { value.setText(if (value.text.toString() == onValue) offValue else onValue) }
            watch(value) { paint(value.text.toString() == onValue) }
            paint(value.text.toString() == onValue)
            register(f.key, value)
            return LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16f), px(12f), px(14f), px(12f))
                setOnClickListener { sw.performClick() }
                addView(labels(f), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(12f) })
                addView(sw)
            }
        }

        /** Other choices = segmented control. */
        fun choiceRow(f: Settings.Field): View {
            val value = EditText(ctx).apply { setText(Settings.text(f.key)) }
            val fill = f.options.size <= 3
            val seg = ui.segmented(f.options.map { it.second }, fill) { value.setText(f.options[it].first) }
            fun paint() = seg.select(f.options.indexOfFirst { it.first == value.text.toString() })
            watch(value) { paint() }
            paint()
            register(f.key, value)
            return LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(16f), px(12f), px(14f), px(12f))
                addView(labels(f))
                addView(seg.view, LinearLayout.LayoutParams(if (fill) MATCH else WRAP, WRAP).apply { topMargin = px(10f) })
            }
        }

        // ------------------------------------------------------------ state

        fun register(key: String, e: EditText) {
            inputs[key] = e
            watch(e) { refreshDirty() }
        }

        fun currentValues() = inputs.mapValues { it.value.text.toString() }

        fun reloadInputs() {
            formConfig = active()   // the inputs now show the active config's values
            inputs.forEach { (k, e) -> e.setText(Settings.text(k)) }
            refreshExtras()
            resetBaseline()
        }

        fun resetBaseline() {
            baseline = currentValues()
            refreshDirty()
        }

        fun refreshDirty() {
            if (!::saveBtn.isInitialized) return
            val changed = inputs.count { (k, e) -> e.text.toString().trim() != baseline[k]?.trim() }
            dirtyDot.background = ui.rounded(if (changed > 0) Ui.WARN else GOOD, 4f)
            dirtyLabel.text = if (changed > 0) "$changed unsaved change${if (changed == 1) "" else "s"}" else "All changes saved"
            saveBtn.background = ui.pressable(if (changed > 0) ACCENT else ACCENT_SOFT, 12f)
        }

        fun active() = Settings.activeProfile(ctx) ?: Settings.DEFAULT_CONFIG

        fun input(hintText: String) = EditText(ctx).apply {
            hint = hintText
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE; textSize = 14f
            setTextColor(TEXT); setHintTextColor(MUTED)
            background = ui.rounded(CARD, 12f)
            setPadding(px(14f), px(10f), px(14f), px(10f))
        }

        fun watch(e: EditText, onChange: () -> Unit) = e.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(x: android.text.Editable?) = onChange()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }
}

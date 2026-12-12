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
    const val PAGE_RODS = 0
    const val PAGE_CONFIGS = 1
    const val PAGE_BASICS = 2

    fun build(ctx: Context, onClose: (() -> Unit)?): View = Builder(ctx, onClose).root

    private class Builder(val ctx: Context, val onClose: (() -> Unit)?) {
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
        lateinit var rodList: LinearLayout
        lateinit var rodSearch: EditText
        lateinit var rodCount: TextView
        lateinit var rodPicked: LinearLayout
        lateinit var rodFilter: Ui.Segmented
        var rodsOwnOnly = false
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
                tabs = ui.segmented(listOf("Rods", "Configs", "Basics", "Advanced"), fill = true) { selectPage(it) }
                addView(tabs.view, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16f), 0, px(16f), px(4f)) })
                addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
                addView(footer())
            }
            pages += page { rodsPage(this) }
            pages += page { configsPage(this) }
            pages += page { basicsPage(this) }
            pages += page { advancedPage(this) }
            pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
            selectPage(PAGE_BASICS)
            resetBaseline()
            refreshConfigs()
            refreshRods()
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
                    setOnClickListener { selectPage(PAGE_CONFIGS) }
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
            val preview = tileRes(name)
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
            refreshRods()
        }

        /** res/drawable-nodpi/rod_<config name as a_b_c>.webp, or 0 when the config has no tile. */
        fun tileRes(config: String) = ctx.resources.getIdentifier(
            "rod_" + config.lowercase().replace("'", "").replace(Regex("[^a-z0-9]+"), "_").trim('_'),
            "drawable", ctx.packageName)

        // ------------------------------------------------------------ rods (the rod picker)

        fun rodsPage(p: LinearLayout) {
            rodSearch = input("⌕  Search rods")
            watch(rodSearch) { refreshRods() }
            p.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(10f), 0, 0)
                addView(rodSearch, LinearLayout.LayoutParams(0, WRAP, 1f))
                rodCount = ui.text("", 12f, MUTED).apply { setPadding(px(12f), 0, px(4f), 0) }
                addView(rodCount)
            })
            p.addView(ui.groupHeader("Your rod"))
            rodPicked = ui.card()
            p.addView(rodPicked)
            rodFilter = ui.segmented(listOf("All rods", "Own config"), fill = true) {
                rodsOwnOnly = it == 1; rodFilter.select(it); refreshRods()
            }
            p.addView(rodFilter.view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14f) })
            rodFilter.select(0)
            rodList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            p.addView(rodList, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(10f) })
            p.addView(ui.text("Tap the rod you fish with: the macro switches to the config that plays it. " +
                "Rods without their own config play the normal bar with Default. List: Fisch wiki on Fandom.",
                12f, MUTED).apply { setPadding(px(6f), px(10f), px(6f), 0) })
        }

        fun refreshRods() {
            if (!::rodList.isInitialized) return
            val active = active()
            val all = Rods.list(ctx)
            val picked = Rods.pickedFor(ctx, active)?.let { c -> all.firstOrNull { it.name == c } }

            rodPicked.removeAllViews()
            rodPicked.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14f), px(12f), px(14f), px(12f))
                addView(rodBadge(picked?.name ?: active, if (picked != null) picked.config else active), LinearLayout.LayoutParams(px(44f), px(44f)))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(12f), 0, 0, 0)
                    addView(ui.text(picked?.name ?: "No rod picked", 15.5f, TEXT, MEDIUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    addView(ui.text("Config · $active", 12f, SUB).apply { setPadding(0, px(1f), 0, 0) })
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
            })
            if (Settings.autoConfig(ctx)) rodPicked.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14f), 0, px(14f), px(12f))
                addView(ui.dot(Ui.WARN))
                addView(ui.text("Auto-pick is on: the macro still switches config from the rod in your hand.", 12f, SUB),
                    LinearLayout.LayoutParams(0, WRAP, 1f))
            })

            val q = rodSearch.text.toString().trim()
            val shown = all.filter { (!rodsOwnOnly || it.ownConfig) && (q.isEmpty() || it.name.contains(q, ignoreCase = true)) }
            rodCount.text = if (shown.size == all.size) "${all.size}" else "${shown.size} / ${all.size}"
            rodList.removeAllViews()
            if (shown.isEmpty()) {
                rodList.addView(ui.text("Nothing matches \"$q\"", 13f, MUTED).apply { setPadding(px(16f), px(16f), px(16f), px(16f)) })
                return
            }
            // A to Z, with a letter caption over each group, one card per letter.
            shown.groupBy { it.name.first().uppercaseChar().let { c -> if (c.isLetter()) c else '#' } }.forEach { (letter, rods) ->
                rodList.addView(ui.groupHeader(letter.toString()))
                rodList.addView(ui.card().apply {
                    rods.forEach { r -> with(ui) { addRow(rodRow(r, r == picked)) } }
                })
            }
        }

        /** Rod row: badge, name, which config plays it; tap to pick. */
        fun rodRow(rod: Rods.Rod, isPicked: Boolean) = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12f), px(9f), px(14f), px(9f))
            background = ui.pressable(Color.TRANSPARENT, 0f)
            addView(rodBadge(rod.name, rod.config), LinearLayout.LayoutParams(px(36f), px(36f)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), 0, px(8f), 0)
                addView(ui.text(rod.name, 14.5f, TEXT, if (isPicked) MEDIUM else Typeface.DEFAULT).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                val mg = minigameCache.getOrPut(rod.config) { Settings.configMinigame(ctx, rod.config) }
                addView(ui.text(if (rod.ownConfig) "Own config · $mg" else "Normal bar · Default", 11.5f,
                    if (rod.ownConfig) SUB else MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (isPicked) addView(ui.text("Picked", 11.5f, Ui.ON_ACCENT, MEDIUM).apply {
                background = ui.accentFill(10f)
                setPadding(px(9f), px(3f), px(9f), px(3f))
            })
            setOnClickListener { pickRod(rod) }
        }

        /** Square badge: the config's minigame tile (crop of the bar) if it has one, else the rod's initial. */
        fun rodBadge(rodName: String, config: String): View {
            val res = if (config != Settings.DEFAULT_CONFIG) tileRes(config) else 0
            return if (res != 0) android.widget.ImageView(ctx).apply {
                setImageResource(res); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(FIELD, 10f); clipToOutline = true
            } else ui.text(rodName.take(1).uppercase(), 15f, SUB, MEDIUM).apply {
                gravity = Gravity.CENTER; background = ui.rounded(FIELD, 10f)
            }
        }

        fun pickRod(rod: Rods.Rod) {
            val err = Rods.choose(ctx, rod)
            if (err == null) { reloadInputs(); pendingDelete = null }
            toast(err ?: if (rod.ownConfig) "${rod.name} · using its \"${rod.config}\" config" else "${rod.name} · using Default")
            refreshConfigs()
            refreshRods()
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

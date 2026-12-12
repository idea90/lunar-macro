package dev.fischmacro

import android.content.Context
import java.io.File
import java.util.Properties

/**
 * Auto appraise (2026-12-12): stand at the Appraiser (Moosewood) holding a fish; ▶ then taps "Can you appraise it
 * again? [price]" over and over and reads the "Appraised <Mutation> <Fish> (×n)" message on the right, until the fish
 * gets a wanted mutation or Shiny/Sparkling, or a limit (tries, C$) is reached. Hand video tune/appraise/appr_hand2.mp4:
 * the choice box shows ~3-4 s after each appraisal, the message ~1 s after the tap; one try ~5 s.
 * Settings are app-wide (files/appraise.properties), not per rod config.
 */
object Appraise {
    /** [maxTries] / [maxSpend] 0 = no limit (∞). */
    class Prefs(val on: Boolean, val wanted: List<String>, val shiny: Boolean, val maxTries: Int, val maxSpend: Long)

    private fun file(ctx: Context) = File(ctx.getExternalFilesDir(null), "appraise.properties")

    fun load(ctx: Context): Prefs {
        val p = Properties(); runCatching { file(ctx).inputStream().use { p.load(it) } }
        val wanted = p.getProperty("wanted", "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        // Attributes (Alpha, Shiny, Sparkling) are picked one by one in `wanted` now; an older "shiny=1" meant both.
        val legacy = if (p.getProperty("shiny") == "1") listOf("Shiny", "Sparkling").filter { it !in wanted } else emptyList()
        return Prefs(p.getProperty("on") == "1",
            wanted + legacy,
            false,
            p.getProperty("maxTries", "50").toIntOrNull() ?: 50,
            p.getProperty("maxSpend", "100000").toLongOrNull() ?: 100000L)
    }

    fun save(ctx: Context, v: Prefs) {
        val p = props(ctx)                                   // keeps the summary keys
        p["on"] = if (v.on) "1" else "0"; p["wanted"] = v.wanted.joinToString(", "); p["shiny"] = if (v.shiny) "1" else "0"
        p["maxTries"] = v.maxTries.toString(); p["maxSpend"] = v.maxSpend.toString()
        store(ctx, p)
    }

    private fun props(ctx: Context) = Properties().apply { runCatching { file(ctx).inputStream().use { load(it) } } }
    private fun store(ctx: Context, p: Properties) { runCatching { file(ctx).outputStream().use { p.store(it, "Lunar Macro auto appraise") } } }

    // ---- money summary: the last run and all time (saved after every try, so the tab shows it live) ----------

    class Summary(val lastTries: Int, val lastSpent: Long, val lastResult: String, val totalTries: Int, val totalSpent: Long)

    fun summary(ctx: Context): Summary = props(ctx).let { p ->
        fun n(k: String) = p.getProperty(k, "0").toLongOrNull() ?: 0L
        Summary(n("lastTries").toInt(), n("lastSpent"), p.getProperty("lastResult", ""), n("totalTries").toInt(), n("totalSpent"))
    }

    private fun update(ctx: Context, f: (Properties) -> Unit) { val p = props(ctx); f(p); store(ctx, p) }

    fun runStarted(ctx: Context) = update(ctx) { it["lastTries"] = "0"; it["lastSpent"] = "0"; it["lastResult"] = "running" }

    fun tried(ctx: Context, cost: Long) = update(ctx) { p ->
        fun add(k: String, v: Long) { p[k] = ((p.getProperty(k, "0").toLongOrNull() ?: 0L) + v).toString() }
        add("lastTries", 1); add("lastSpent", cost); add("totalTries", 1); add("totalSpent", cost)
    }

    fun runEnded(ctx: Context, result: String) = update(ctx) { it["lastResult"] = result }

    fun resetTotals(ctx: Context) = update(ctx) { it["totalTries"] = "0"; it["totalSpent"] = "0" }

    /** "1,234 C$" */
    fun money(v: Long) = "%,d C$".format(v)

    /** The price in a choice line like `["Can you appraise it again? [77 C$]"]`, `[1,250 C$]` or `[1.2K C$]`; null if
     *  none. OCR (live run 2026-12-12) reads the "[" as "(" or drops it ("(117C$]", "111 C$]", "(60 CS))"). */
    fun price(line: String): Long? {
        val m = Regex("""([\d][\d.,]*)\s*([kKmMbB]?)\s*C\s*[${'$'}S5]""").find(line) ?: return null
        val n = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val mult = when (m.groupValues[2].lowercase()) { "k" -> 1e3; "m" -> 1e6; "b" -> 1e9; else -> 1.0 }
        return Math.round(n * mult)
    }

    /**
     * What in the "Appraised …" message ([toast], OCR) is wanted: a mutation from [wanted] (1 wrong letter allowed per
     * 7, like rod names) or Shiny/Sparkling; null if nothing. Only the words after "Appraised" count.
     */
    fun hit(toast: String, wanted: List<String>, shiny: Boolean): String? {
        val i = toast.indexOf("ppraised", ignoreCase = true)
        if (i < 0 || isWeightLine(toast)) return null
        val t = toast.substring(i + 8).lowercase().replace(Regex("""\(.*"""), "")   // drop "(×4)" and after
        val words = t.split(Regex("""[^a-z']+""")).filter { it.isNotEmpty() }
        val keys = wanted + if (shiny) listOf("Shiny", "Sparkling") else emptyList()
        for (k in keys) {
            val kw = k.lowercase().split(Regex("""[^a-z']+""")).filter { it.isNotEmpty() }
            if (kw.isEmpty()) continue
            val joined = kw.joinToString(" ")
            val hay = words.joinToString(" ")
            // the message is italic, coloured and runs off the screen edge: OCR garbles it ("Sparkling" read
            // "spakkIng" / "spakKUNg", live run 2026-12-12), so longer names allow 1-2 wrong letters
            val edits = when { joined.length >= 9 -> 3; joined.length >= 7 -> 2; joined.length >= 5 -> 1; else -> 0 }
            val ok = if (edits > 0) Settings.approxContains(hay, joined, edits)
                else Regex("""(^| )${Regex.escape(joined)}( |$)""").containsMatchIn(hay)
            if (ok) return k
        }
        return null
    }

    /** Built-in fallback (offline / first start): everything the wiki listed with Appraisal as a source (fischipedia
     *  Category:Mutations, read 2026-12-12; 71 incl. Shiny/Sparkling, which have their own switch). [refreshFromWiki]
     *  replaces it with the live list. Event ones only roll during their event. Aether, Ascended & co
     *  are NOT appraisable. Sorted by sell multiplier. */
    /** Attributes stack on top of a mutation (a fish has one mutation, any of these); listed apart from mutations. */
    val ATTRIBUTES = listOf(M("Alpha", 2.5f), M("Shiny", 1.85f), M("Sparkling", 1.85f))

    /** [chance] = % per appraisal from the Appraiser page's table (permanent ones; null = not in it, e.g. events). */
    class M(val name: String, val mult: Float, val event: Boolean = false, val chance: Float? = null)
    val MUTATIONS = listOf(
        M("Super-Tanned", 10f, true),
        M("Jack-o'", 9.5f, true),
        M("Popsicle", 8.16f, true),
        M("Birthday", 8f, true),
        M("Jingle Bell", 8f, true),
        M("Paradise", 8f, true),
        M("Petrified", 8f, false, 0.065f),
        M("Gusty", 7.5f, false, 0.109f),
        M("Mourned", 7.5f, false, 0.022f),
        M("Liberty", 7.42f, true),
        M("Eldritch", 7f, true),
        M("Shrouded", 7f, false, 0.022f),
        M("Sweet", 7f, true),
        M("Tropical", 7f, true),
        M("Summer", 6.2f, true),
        M("Lucky Gold", 6.14f, true),
        M("Beached", 6f, true),
        M("Bioluminescent", 6f, false, 0.435f),
        M("Doomed", 6f, true),
        M("Frightful", 6f, true),
        M("Eerie", 6f, true),
        M("Fallen", 6f, false, 0.043f),
        M("Gravy", 6f, true),
        M("Grim", 6f, true),
        M("Spooky", 6f, true),
        M("Vile", 6f, true),
        M("Abyssal", 5.5f, false, 0.109f),
        M("Mythical", 5.5f, false, 0.022f),
        M("Spirit", 5.2f, false, 0.033f),
        M("Gingerbread", 5f, true),
        M("Greedy", 5f, false, 0.033f),
        M("Merry", 5f, true),
        M("Peppermint", 5f, true),
        M("Thankful", 5f, true),
        M("Boreal", 4f, false, 0.043f),
        M("Crimson", 4f, false, 0.065f),
        M("Entrenched", 4f, false, 0.217f),
        M("Pumpkin", 4f, true),
        M("Vined", 3.5f, false, 0.087f),
        M("Fossilized", 3.3f, false, 0.087f),
        M("Minty", 3.2f, true),
        M("Ghastly", 3f, true),
        M("Hexed", 3f, false, 0.326f),
        M("Scorched", 3f, false, 0.196f),
        M("Sinister", 2.9f, true),
        M("Honey", 2.6f, false, 0.065f),
        M("New Years", 2.6f, true),
        M("Alpha", 2.5f),
        M("Midas", 2.5f, false, 0.065f),
        M("Lunar", 2.5f, false, 0.435f),
        M("Webbed", 2.5f, true),
        M("Festive", 2.4f, true),
        M("Jolly", 2.2f, true),
        M("Electric", 2.1f, false, 0.326f),
        M("Beachy", 2f, true),
        M("Coral", 1.8f, false, 0.109f),
        M("Silver", 1.8f, false, 0.326f),
        M("Glossy", 1.6f, false, 0.543f),
        M("Albino", 1.5f, false, 0.652f),
        M("Darkened", 1.5f, false, 0.652f),
        M("Frozen", 1.5f, false, 0.217f),
        M("Mosaic", 1.5f, false, 0.217f),
        M("Tanned", 1.5f, true),
        M("Negative", 1.3f, false, 0.652f),
        M("Translucent", 1.3f, false, 0.435f),
        M("Amber", 1.2f, false, 0.174f),
        M("Corn", 1.02f, true),
        M("Poisoned", 0.9f, false, 0.109f),
        M("Decayed", 0.45f, false, 0.109f))

    // ---- the list, kept up to date from the wiki (the app's INTERNET permission; public pages, no account) --------

    private fun cacheFile(ctx: Context) = File(ctx.getExternalFilesDir(null), "mutations_wiki.tsv")

    /** The wiki's appraisable list if fetched before, else the built-in one. */
    fun mutations(ctx: Context): List<M> = runCatching {
        cacheFile(ctx).readLines().mapNotNull { l -> l.split('\t').takeIf { it.size >= 3 }?.let { M(it[0], it[1].toFloat(), it[2] == "1", it.getOrNull(3)?.toFloatOrNull()) } }
    }.getOrNull()?.takeIf { it.size >= 20 } ?: MUTATIONS

    /** The cached list is older than a day (or missing). */
    fun stale(ctx: Context) = System.currentTimeMillis() - cacheFile(ctx).lastModified() > 24 * 3600_000L ||
        runCatching { cacheFile(ctx).useLines { l -> l.firstOrNull()?.count { it == '\t' } ?: 0 } < 3 }.getOrDefault(true)   // saved before chances were kept

    /** Name -> base % per try from the Appraiser page's "Appraisal Chances" table (its rendered HTML). */
    fun chanceTable(html: String): Map<String, Float> {
        val i = html.indexOf("Appraisal Chances"); if (i < 0) return emptyMap()
        val t = html.substring(i).let { it.substring(0, it.indexOf("</table>").takeIf { e -> e > 0 } ?: it.length) }
        return Regex("""<tr[\s\S]*?</tr>""").findAll(t).mapNotNull { r ->
            val cells = r.value.replace(Regex("<[^>]+>"), " ").replace("&#160;", " ").trim().split(Regex("""\s+"""))
            val k = cells.indexOfFirst { it.startsWith("~") && it.endsWith("%") }
            if (k < 1) null else cells.subList(0, k).joinToString(" ") to (cells[k].trim('~', '%').toFloatOrNull() ?: return@mapNotNull null)
        }.toMap()
    }

    /** One mutation page's wikitext -> an entry if its infobox `source` lists Appraisal (Shiny/Sparkling left out:
     *  they have their own switch). */
    fun fromWikitext(title: String, text: String): M? {
        fun field(k: String) = Regex("""\|\s*$k\s*=\s*([^\n|]*)""").find(text)?.groupValues?.get(1)?.trim().orEmpty()
        if (!field("source").contains("Appraisal", true)) return null
        val name = title.removeSuffix(" (Mutation)").trim()
        if (name == "Shiny" || name == "Sparkling") return null
        val x = field("value").replace(Regex("""[^0-9.]"""), "").toFloatOrNull() ?: return null
        return M(name, x, field("type").let { it.contains("Event", true) || it.contains("Limited", true) })
    }

    /**
     * Fetch every page in the wiki's Category:Mutations (MediaWiki API, 50 pages a request, ~9 requests) and keep the
     * appraisable ones. Blocking: call off the main thread. Returns the count, or null on failure (the old list stays).
     */
    fun refreshFromWiki(ctx: Context): Int? = runCatching {
        val api = "https://fischipedia.org/w/api.php?format=json&"
        fun get(q: String): org.json.JSONObject {
            val c = java.net.URL(api + q).openConnection() as java.net.HttpURLConnection
            c.setRequestProperty("User-Agent", "LunarMacro-app/1.0"); c.connectTimeout = 10_000; c.readTimeout = 15_000
            return org.json.JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        }
        val titles = ArrayList<String>(); var cont = ""
        repeat(10) {
            val j = get("action=query&list=categorymembers&cmlimit=500&cmnamespace=0&cmtitle=Category:Mutations$cont")
            val m = j.getJSONObject("query").getJSONArray("categorymembers")
            for (i in 0 until m.length()) titles += m.getJSONObject(i).getString("title")
            val next = j.optJSONObject("continue")?.optString("cmcontinue") ?: return@repeat
            cont = "&cmcontinue=" + java.net.URLEncoder.encode(next, "UTF-8")
        }
        val out = ArrayList<M>()
        for (chunk in titles.distinct().chunked(50)) {
            val j = get("action=query&prop=revisions&rvprop=content&rvslots=main&titles=" +
                java.net.URLEncoder.encode(chunk.joinToString("|"), "UTF-8"))
            val pages = j.getJSONObject("query").getJSONObject("pages")
            for (k in pages.keys()) {
                val pg = pages.getJSONObject(k)
                val text = pg.optJSONArray("revisions")?.optJSONObject(0)?.optJSONObject("slots")?.optJSONObject("main")?.optString("*") ?: continue
                fromWikitext(pg.getString("title"), text)?.let { out += it }
            }
        }
        if (out.size < 20) error("only ${out.size} found")
        out.sortByDescending { it.mult }
        // chances per try from the Appraiser page's table (rendered HTML: "Name ~0.652% ~0.717% …" rows)
        val chance = runCatching {
            val html = get("action=parse&prop=text&formatversion=2&page=Appraiser").getJSONObject("parse").getString("text")
            chanceTable(html)
        }.getOrDefault(emptyMap())
        val full = out.map { m -> M(m.name, m.mult, m.event, chance[m.name]) }
        cacheFile(ctx).writeText(full.joinToString("\n") { "${it.name}\t${it.mult}\t${if (it.event) 1 else 0}\t${it.chance ?: ""}" })
        out.size
    }.getOrNull()

    /** "Weight Appraised ↑ …" (the second line of the message), however OCR spells "Weight" ("Werght", "Welght"). */
    fun isWeightLine(s: String) = Regex("""w\s*[ea][ir1l]\s*g\s*h\s*t""", RegexOption.IGNORE_CASE).containsMatchIn(s.substringBefore("ppraised"))

    /** The "Appraised <mutation> <fish>" line among OCR lines (not the "Weight Appraised" one). */
    fun appraisedLine(lines: List<String>): String? = lines.firstOrNull { it.contains("ppraised", true) && !isWeightLine(it) }

    // Where things are (fractions of the landscape screen), from the hand video.
    const val CHOICE_X0 = 0.38f; const val CHOICE_X1 = 0.82f; const val CHOICE_Y0 = 0.43f; const val CHOICE_Y1 = 0.63f
    const val TOAST_X0 = 0.60f; const val TOAST_X1 = 1.0f; const val TOAST_Y0 = 0.56f; const val TOAST_Y1 = 0.72f
    // Her price question "Sure! That'll cost 180 C$. Ready?" sits at y ~0.42, the "1. Yes!" line ~0.087 h under it
    // (live run 2026-12-12, frame at video 65 s).
    const val READY_Y0 = 0.35f; const val READY_Y1 = 0.48f; const val YES_BELOW = 0.087f

    /** The "1. ["Yes!"]" choice, however OCR spells it ("Yes", "Ves", "Y es"). */
    fun isYes(s: String) = Regex("""\by\s*e\s*s\b|\bves\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)
    const val DIALOG_WAIT_MS = 15_000L    // no choice box this long = not at the Appraiser: stop
    const val RESULT_WAIT_MS = 4_000L
}

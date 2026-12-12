package dev.fischmacro

import android.content.Context

/**
 * The rod picker's list (Settings → Rods): every rod in Fisch, and which config plays it.
 *
 * Picking a rod switches to the config whose "Rod name in game" (rodNames) is part of the rod's name,
 * or to Default when no config has it (most rods play the normal bar). The pick is kept in
 * `chosen_rod.txt` so the picker and the main screen can show it.
 *
 * To add a rod: add its in-game name to [CATALOG]. Rods that a config names always show, even if
 * they're missing here, so a new built-in config never needs this list.
 */
object Rods {
    /** Source: see SOURCE. Names as the wiki writes them. */
    const val SOURCE = "fisch.fandom.com/wiki/Fishing_Rods (read 2026-12-12)"

    val CATALOG: List<String> = listOf(
        "Flimsy Rod", "Training Rod", "Plastic Rod", "Carbon Rod", "Long Rod", "Fast Rod", "Lucky Rod",
        "Fischer's Rod", "Stone Rod", "Phoenix Rod", "Steady Rod", "Fortune Rod", "Rapid Rod",
        "Magnet Rod", "Wildflower Rod", "Nocturnal Rod", "Aurora Rod",
        "Precision Rod", "Wisdom Rod", "Resourceful Rod", "Voyager Rod", "Riptide Rod", "Seasons Rod",
        "The Lost Rod", "Spiritbinder", "Celestial Rod", "Rod Of The Eternal King", "Rod Of The Forgotten Fang",
        "Necrotic Rod", "Evil Pitchfork", "Elder Mossripper", "Toxic Spire Rod", "Vineweaver Rod",
        "Arctic Rod", "Ice Warpers Rod", "Avalanche Rod", "Crystalized Rod", "Summit Rod", "Scurvy Rod",
        "Tempest Rod", "Abyssal Specter Rod", "Poseidon Rod", "Zeus Rod", "Kraken Rod",
        "Depthseeker Rod", "Champions Rod", "Reinforced Rod", "The Boom Ball", "Midas Rod", "Mythical Rod",
        "Kings Rod", "Brick Rod", "Friendly Rod", "Carrot Rod", "Spooky Rod", "Trident Rod", "Volcanic Rod",
        "Rainbow Cluster Rod", "Great Dreamer Rod", "Sunken Rod", "Auric Rod", "Rod Of The Depths", "Onirifalx",
        "Rod Of The Exalted One", "Destiny Rod", "Scarlet Spincaster Rod", "Wicked Fang Rod", "Ruinous Oath",
        "Challenger's Rod", "Great Rod of Oscar", "Luminescent Oath", "Cerulean Fang Rod", "Heaven's Rod",
        "Duskwire", "Ethereal Prism Rod", "Fabulous Rod", "Rod Of The Zenith", "No-Life Rod", "Seraphic Rod",
        "Wind Elemental", "Tryhard Rod", "Cinder Block Rod", "Random Rod", "Rose Rend", "Scarlet Ravager",
        "Magma Rod", "Fungal Rod",
        "Eidolon Rod", "Dreambreaker", "Bat Whisperer Rod", "Dusekkar Rod", "Jack-o-Blazer", "Vinefang Rod",
        "Haunted Rod", "Relic Rod", "Antler Rod", "North-Star Rod", "Candy Cane Rod", "Krampus's Rod",
        "Frost Warden Rod", "Fischmas Rod", "Frostfire Rod", "Firework Rod", "Shamrock Rod", "Egg Rod",
        "Brick Built Rod", "Superstar Rod", "Mission Specialist's Rod", "Paleontologist's Rod", "Fixer's Rod",
        "Smurf Rod", "Popsicle Rod", "Tidal Wave Rod", "Paper Fan Rod", "Rod of the Cosmos",
        "Sovereign Doombringer", "Clickbait Caster", "View Smasher", "Fish Photographer", "Paintbrush",
        "nilCaster", "Pen Rod", "Frostbane Rod", "Sanguine Spire", "Katana Rod", "Sword of Darkness",
        "Original No-Life Rod", "Electric Guitar", "Upside-Down Rod", "Bone Blade",
    )

    /** A rod in the picker: its name and the config that plays it. */
    data class Rod(val name: String, val config: String) {
        val ownConfig get() = config != Settings.DEFAULT_CONFIG
    }

    internal fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * The config for [rod] among [configs] (config name → its rodNames): the config with the longest
     * rod name that is part of [rod]'s name ("Lullaby" → "Lullaby Rod"), else Default. Exact text
     * only: the OCR fuzziness of Settings.configForRod isn't needed for names typed in this list.
     */
    internal fun configFor(rod: String, configs: Map<String, List<String>>): String {
        val r = key(rod)
        var best = Settings.DEFAULT_CONFIG; var bestLen = 0
        for ((config, names) in configs) for (n in names) {
            val k = key(n)
            if (k.length >= 4 && k.length > bestLen && r.contains(k)) { best = config; bestLen = k.length }
        }
        return best
    }

    /** Every rod (the catalog plus rods the configs name), A to Z, each with its config. */
    internal fun list(configs: Map<String, List<String>>): List<Rod> {
        val names = LinkedHashMap<String, String>()
        CATALOG.forEach { n -> names.putIfAbsent(key(n), n) }
        // A config's rod name that is part of a listed name ("Lullaby" in "Lullaby Rod") is that rod already.
        configs.values.flatten().filter { n -> key(n).length >= 4 && names.keys.none { it.contains(key(n)) } }
            .forEach { n -> names.putIfAbsent(key(n), n) }
        return names.values.map { Rod(it, configFor(it, configs)) }.sortedBy { it.name.lowercase() }
    }

    fun list(ctx: Context): List<Rod> =
        list(Settings.profileNames(ctx).associateWith { Settings.rodNamesOf(ctx, it) })

    private fun chosenFile(ctx: Context) = Settings.appFile(ctx, "chosen_rod.txt")

    /** The file holds two lines: the rod picked last, then the config it switched to. */
    private fun chosenLines(ctx: Context): List<String> =
        runCatching { chosenFile(ctx).readLines().map { it.trim() } }.getOrDefault(emptyList())

    /** The rod picked last, or null. */
    fun chosen(ctx: Context): String? = chosenLines(ctx).firstOrNull()?.ifEmpty { null }

    /** The picked rod while [activeConfig] is still the config it switched to (cheap: no config reads). */
    fun pickedFor(ctx: Context, activeConfig: String): String? {
        val l = chosenLines(ctx)
        return if (l.size >= 2 && l[0].isNotEmpty() && l[1] == activeConfig) l[0] else null
    }

    /** Picks [rod]: switches to its config and remembers it. Returns an error or null. */
    fun choose(ctx: Context, rod: Rod): String? {
        val err = Settings.loadProfile(ctx, rod.config)
        if (err == null) runCatching { chosenFile(ctx).writeText(rod.name + "\n" + rod.config + "\n") }
        return err
    }
}

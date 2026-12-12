package dev.fischmacro

import kotlin.math.abs

import android.content.Context
import android.util.Log
import java.io.File
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * All user-adjustable settings. Edited in the app (Settings screen) and stored in
 *   /sdcard/Android/data/dev.fischmacro/files/profiles/<config>.properties (the ACTIVE config)
 * which can also be pushed over adb. Re-read before every cast and every reel,
 * so changes apply without restarting the macro.
 *
 * Positions are fractions of the landscape screen: 0 = left/top, 1 = right/bottom.
 */
object Settings {
    enum class Kind { DECIMAL, NUMBER, TEXT, CHOICE }

    class Field(val key: String, val section: String, val label: String, val help: String,
                val default: String, val kind: Kind,
                /** CHOICE only: stored value to button label. */
                val options: List<Pair<String, String>> = emptyList(),
                /** Shown on the simple "Basics" tab; everything else is under Advanced. */
                val basic: Boolean = false)

    val fields = listOf(
        // ---- Casting
        Field("minigame", "Cast", "Minigame", "What happens after a bite with this rod.",
            "reel", Kind.CHOICE, listOf("reel" to "Reel bar", "rhythm" to "Rhythm", "zodiac" to "Stellarwave", "clock" to "Lullaby clock", "dual" to "Two bars"), basic = true),
        Field("rodNames", "Cast", "Rod name in game", "With auto-pick on, this config is used when the rod in your hand has this name (comma separate several). Empty = never picked automatically.",
            "", Kind.TEXT, basic = true),
        Field("rodSlot", "Cast", "Rod's hotbar slot", "The macro picks this slot before casting if the rod isn't in your hand.",
            "1", Kind.CHOICE, listOf("0" to "Off") + (1..9).map { "$it" to "$it" }, basic = true),
        Field("pauseMode", "Cast", "When paused", "Pause capture: stops reading the screen, resumes instantly. Stop recording: ends screen recording (saves the most battery), but ▶ asks for screen-share permission again.",
            "capture", Kind.CHOICE, listOf("capture" to "Pause capture", "stop" to "Stop recording"), basic = true),
        Field("castX", "Cast", "Rod button X", "Where to hold to cast (0 = left, 1 = right).", "0.809", Kind.DECIMAL),
        Field("castY", "Cast", "Rod button Y", "0 = top, 1 = bottom.", "0.699", Kind.DECIMAL),
        Field("castHoldMs", "Cast", "Cast power", "How long to hold the cast, in milliseconds. Longer = further.", "900", Kind.NUMBER, basic = true),
        Field("startDelayMs", "Cast", "Start delay (ms)", "Wait after pressing Start before the first cast.", "1500", Kind.NUMBER),

        // ---- Shake
        Field("biteTimeoutS", "Shake", "Recast after (seconds)", "If nothing bites for this long, reel in and cast again.", "30", Kind.NUMBER, basic = true),
        Field("shakeTapPauseMs", "Shake", "Pause after SHAKE tap (ms)", "Lower = faster shaking.", "50", Kind.NUMBER),
        Field("shakeRingBrightness", "Shake", "SHAKE ring brightness", "Ring must be at least this bright (0-255). Lower if SHAKE is missed.", "120", Kind.NUMBER),
        Field("shakeInsideMax", "Shake", "SHAKE inside darkness", "Inside of the button must be at most this bright (0-255).", "95", Kind.NUMBER),
        Field("shakeRingHits", "Shake", "SHAKE ring points needed", "Of 16 points on the ring. Lower = finds half-hidden buttons, but more false taps.", "12", Kind.NUMBER),

        // ---- Reel: detection
        Field("reelY", "Reel bar", "Bar row Y", "A line through the reel bar.", "0.819", Kind.DECIMAL),
        Field("reelXStart", "Reel bar", "Bar left edge X", "Just inside the left end of the track.", "0.323", Kind.DECIMAL),
        Field("reelXEnd", "Reel bar", "Bar right edge X", "Just inside the right end of the track.", "0.677", Kind.DECIMAL),
        Field("fishColors", "Reel bar", "Fish line colours", "Hex colour:tolerance, comma separated. Add one for new custom bars.", "434B5B:20, 000000:12", Kind.TEXT),
        Field("fishCheckUp", "Reel bar", "Fish line height above", "The fish line must be the fish colour this far above the bar row too (fraction of height). Lower for rods with a short fish line.", "0.014", Kind.DECIMAL),
        Field("fishCheckDown", "Reel bar", "Fish line height below", "...and this far below it.", "0.037", Kind.DECIMAL),
        Field("fishRim", "Reel bar", "Fish edge brightness", "0 = off. Otherwise a fish line only counts if the pixels just outside it on both sides are at least this bright (R+G+B). Stops dark scenery behind a see-through track passing as the fish.", "0", Kind.NUMBER),
        Field("reelYAlt", "Reel bar", "Second bar row Y", "0 = none. Tried when the bar row finds no reel: for rod skins drawn differently (Masterline Rod's Sanctuarium Lucis skin is read on its bar's bottom outline).", "0", Kind.DECIMAL),
        Field("trackDark", "Reel bar", "Dark track share", "Brightness mode: this share of the track beside the bar must be clearly darker than the bar (stops text and scenery passing as a reel). 0 = off, for skins with a light track (Masterline Rod).", "0.7", Kind.DECIMAL),
        Field("dualTracks", "Reel bar", "Two-bar tracks", "Two bars minigame only: left track's ends, then the right track's (screen fractions, comma separated).", "0.122, 0.482, 0.518, 0.877", Kind.TEXT),
        Field("fishMode", "Reel bar", "Find the fish by", "Colour: a tall line in the fish colours (most rods). Stands out: whatever breaks the bar's smooth colour - Stellarwave's reel bar, whose fish is a see-through marker.",
            "color", Kind.CHOICE, listOf("color" to "Colour", "contrast" to "Stands out", "blade" to "Blade (Oppressor)")),
        Field("fishContrast", "Reel bar", "Fish stand-out strength", "Stands-out mode only: how different (R+G+B) from the bar around it the fish must be.", "150", Kind.NUMBER),
        Field("barMode", "Reel bar", "Find the bar by", "Brightness: bar is brighter than the track (most rods). Edges: bar has glowing edges in a set colour (Pinion Aria, whose bar goes darker than the track).",
            "brightness", Kind.CHOICE, listOf("brightness" to "Brightness", "edges" to "Glowing edges", "dark" to "Darkness", "pale" to "Pale (Masterline)", "warm" to "Tan/orange (MiguRod)", "lavender" to "Lavender (Maelstrom)")),
        Field("barTracking", "Reel bar", "Bar tracking", "Smart: also predict where the bar goes from your presses, skip readings that jump away from that, and fill short gaps (up to 150 ms) with the prediction. Classic: read the bar fresh every frame.",
            "smart", Kind.CHOICE, listOf("smart" to "Smart", "classic" to "Classic")),
        Field("recordReels", "Reel bar", "Record reels (debug builds)", "Saves every reel round's bar rows to reel_rec/ for testing the bar tracker on the laptop. ~15 MB per reel. Does nothing in release builds.",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("barEdgeColor", "Reel bar", "Bar edge colour", "Edges mode only: hex colour:tolerance of the bar's edges.", "B4ECFC:18", Kind.TEXT),
        Field("barBrightness", "Reel bar", "Bar brightness (R+G+B)", "Brighter than this = your bar. Must be above the empty track.", "215", Kind.NUMBER),
        Field("barRedness", "Reel bar", "Red bar strength", "For red bars (Tryhard config): red minus the average of green+blue. 0 = off.", "0", Kind.NUMBER),

        // ---- Reel: control
        Field("accelHold", "Reel control", "Bar push when holding", "How fast the bar speeds up while held (screen widths/s²). Lower = brakes earlier going left.", "0.6", Kind.DECIMAL),
        Field("accelRelease", "Reel control", "Bar pull when released", "How fast it speeds up left when let go. Lower = lets go earlier going right (less overshoot).", "1.5", Kind.DECIMAL),
        Field("latency", "Reel control", "Reaction delay (s)", "Delay between seeing the screen and the game reacting. Raise if it still overshoots.", "0.05", Kind.DECIMAL),
        Field("reelStyle", "Reel control", "Reel style", "Hold & release: hold until the bar would overshoot, then let go (the bar keeps swinging a little). Steady pulses: near the fish, tap quickly to keep the bar still on it.",
            "hold", Kind.CHOICE, listOf("hold" to "Hold & release", "pulse" to "Steady pulses"), basic = true),
        Field("pulseKp", "Reel control", "Pulse: pull to fish", "Steady pulses only: how hard the bar is pulled toward the fish. Higher = follows closer, too high = wobbles.", "20", Kind.DECIMAL),
        Field("pulseKd", "Reel control", "Pulse: braking", "Steady pulses only: how much bar speed is damped. Raise if it wobbles, lower if it's slow to follow.", "6", Kind.DECIMAL),
        Field("parry", "Reel control", "Parry (Oppressor)", "Oppressor: when TAP HERE shows, steer the bar onto the projectile's landing marker and tap the box just before it lands (a miss costs control, progress and a 2 s stun).",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("parryDelayMs", "Reel control", "Parry: extra wait (ms)", "The tap goes when the marker's brackets have closed on it (~0.1-0.4 s before it lands). Add a little if parries say MISS because the tap came too early.", "0", Kind.NUMBER),
        Field("miguWatch", "Reel control", "Dodge + counterattack (MiguRod)", "MiguRod with its mastery: keep the bar off the red \"!\" marks before the slashes land, and tap TAP when the meter's line reaches the centre (up to +20% progress).",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("miguLeadMs", "Reel control", "Counterattack tap lead (ms)", "Tap this long before the line reaches the centre (covers the phone's delay).", "80", Kind.NUMBER),
        Field("chargeRelease", "Reel control", "Charge and release (Maelstrom)", "Maelstrom: with the fish in the bar, hold until the charge meter above the bar is nearly full, then let go (+15% progress above 80%).",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("chargeLeadMs", "Reel control", "Charge release lead (ms)", "Let go this early, so the release lands at the target fill (covers the phone's delay).", "100", Kind.NUMBER),
        Field("recordCheck", "Reel control", "Record check (Record Breaker)", "Record Breaker: when the record shows, tap it as the white marker reaches the yellow part of the arc (Crit; pink = Hit). A missed check costs 9% progress and slows the bar.",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("recordLeadMs", "Reel control", "Record: tap lead (ms)", "How early to tap before the marker reaches the yellow (touch + game delay). Raise it if taps land past the yellow, lower it if before.", "100", Kind.NUMBER),
        Field("inputBonus", "Reel control", "Fast taps on the fish (Requiem)", "Requiem: every press and release while the fish is on the bar gives +5% progress. On = while the fish is inside the bar, switch press/release every few ms (below) instead of slow pulses.",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("inputBonusMs", "Reel control", "Fast taps: press/release length (ms)", "With fast taps on: how long each press and each release lasts while the fish is in the bar. Lower = more +5% bonuses, if the game counts them.", "50", Kind.NUMBER),
        Field("pulseMinMs", "Reel control", "Pulse: shortest press (ms)", "Steady pulses only: shortest hold or release. Raise if the game misses short taps.", "50", Kind.NUMBER),
        Field("velSmooth", "Reel control", "Speed smoothing", "0-1. Higher reacts faster to the bar changing speed.", "0.5", Kind.DECIMAL),
        Field("bias", "Reel control", "Aim offset", "Aim this far right (+) or left (-) of the bar centre.", "0", Kind.DECIMAL),
        Field("holdX", "Reel control", "Press X", "Where to press while reeling.", "0.5", Kind.DECIMAL),
        Field("holdY", "Reel control", "Press Y", "", "0.5", Kind.DECIMAL),
        Field("lostMs", "Reel control", "Reel over after (ms)", "Fish line gone this long = reel finished.", "1500", Kind.NUMBER),
        Field("rhythmLanes", "Rhythm", "Lane positions X", "Centre of each lane's target ring, left to right (comma separated).", "0.303, 0.434, 0.566, 0.696", Kind.TEXT),
        Field("rhythmY", "Rhythm", "Target ring Y", "Height of the target rings.", "0.766", Kind.DECIMAL),
        Field("rhythmOffsetMs", "Rhythm", "Tap timing (ms)", "Each note is tapped once, when it's predicted to reach its ring, shifted by this. Negative = earlier. Raise if you get Good/Bad from tapping early, lower if late.", "-50", Kind.NUMBER),
        Field("laserPark", "Reel control", "Laser warning (Blade Of Glorp)", "When the lime ! flashes in the middle of the screen, park the bar still on the fish so it stays in the bar through the laser strike (+10% progress).",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("zones", "Reel control", "Zones (Noiseform)", "When a warning shape flashes in the middle of the screen (black ▲, white □ or green ●), steer the bar onto the zone with that shape before the beam strikes (+20% progress; a wrong zone costs control).",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On")),
        Field("flipAtProgress", "Reel control", "Controls flip at progress (Dreambreaker)", "Dreambreaker: from this much progress (0.4 = 40%) the controls are inverted (hold = left). The macro reads the progress bar and presses the other way while it's at or above this. 0 = off.",
            "0", Kind.DECIMAL),
        Field("noteChase", "Notes", "Catch falling notes", "Pinion Aria-style rods: catch the ♪ notes falling onto the bar.",
            "off", Kind.CHOICE, listOf("off" to "Off", "on" to "On"), basic = true),
        Field("noteChaseFrom", "Notes", "Start chasing a note at", "How far a note must have fallen (0 = top of search area, 1 = bar) before the bar leaves the fish for it.", "0.3", Kind.DECIMAL),
        Field("noteFarDistance", "Notes", "Far note distance", "Notes further than this from the bar (fraction of the track) are chased twice as early.", "0.4", Kind.DECIMAL),
        Field("noteMemoryMs", "Notes", "Stick to a note for (ms)", "Keep chasing a note this long after it was last seen, so the bar doesn't jump back to the fish when a note flickers.", "500", Kind.NUMBER),
        Field("noteColors", "Notes", "Note colours", "Hex colour:tolerance of the falling notes.", "C8C0F0:30", Kind.TEXT),
        Field("noteTop", "Notes", "Look for notes from Y", "Top of the search area. Higher = sees notes earlier.", "0.10", Kind.DECIMAL),
        Field("noteBottom", "Notes", "Look for notes down to Y", "Bottom of the search area (just above the bar).", "0.79", Kind.DECIMAL),
        Field("lullabyMode", "Cast", "Lullaby mode", "The mode you picked for the Lullaby rod in the game. Resistant: tap on the small top mark. Quickening: tap as the hand enters the big light zone. Strengthening: tap in the middle of the light zone at the top (each hit adds progress speed). Fortuitous: tap as the hand enters the big light zone on the right. Prismatic: tap on the two end marks. Serenity (not seen): any mark, or the end marks if those are the only ones.",
            "resistant", Kind.CHOICE, listOf("resistant" to "Resistant", "quickening" to "Quickening", "strengthening" to "Strengthening",
                "fortuitous" to "Fortuitous", "prismatic" to "Prismatic", "serenity" to "Serenity"), basic = true),
        Field("zodiacMode", "Cast", "Stellarwave puzzle", "Auto: signs appear one by one in zodiac order - the macro remembers the order and taps each once. You play: it waits while you solve it.",
            "auto", Kind.CHOICE, listOf("auto" to "Auto", "manual" to "You play"), basic = true),
        Field("zodiacSlotsX", "Zodiac", "Sign positions X", "Centre of each of the 12 sign slots on the bar, left to right.",
            "0.1753, 0.2343, 0.2933, 0.3527, 0.4113, 0.4703, 0.5293, 0.5879, 0.6469, 0.7063, 0.7661, 0.8251", Kind.TEXT),
        Field("zodiacY", "Zodiac", "Sign row Y", "Height of the row of signs to tap.", "0.875", Kind.DECIMAL),
        Field("zodiacAppear", "Zodiac", "Sign appear threshold", "How much a slot's outline detail must rise to count as a sign appearing. Raise if it taps empty slots, lower if it misses signs.", "10000", Kind.NUMBER),
        // ---- Moon clock: a hand swings over a half-ring above the bar; tap as it reaches the mark.
        Field("clockX", "Clock", "Dial centre X", "Centre of the moon dial (where the hand pivots).", "0.5017", Kind.DECIMAL),
        Field("clockY", "Clock", "Dial centre Y", "", "0.8139", Kind.DECIMAL),
        Field("clockRadius", "Clock", "Ring radius", "Middle of the black ring, as a fraction of screen height.", "0.1435", Kind.DECIMAL),
        Field("clockLeadMs", "Clock", "Tap early by (ms)", "The hand is fast: tap this long before it reaches the mark. Raise if the moon flashes red after the mark, lower if before.", "60", Kind.NUMBER),
        Field("afterCatchMs", "Reel control", "Wait after catch (ms)", "Pause before the next cast.", "2000", Kind.NUMBER),
    )

    private val values = ConcurrentHashMap<String, String>()

    init { fields.forEach { values[it.key] = it.default } }


    /** Current value text for a field (for the Settings screen). */
    fun text(key: String): String = values[key] ?: fields.first { it.key == key }.default

    /** Loads the active config (the settings ARE the active config file). */
    fun load(ctx: Context) {
        // Build the new values aside, then swap them in: load() runs on the main thread (overlay
        // refresh) while the macro thread reads settings every frame - it must never see a
        // half-loaded state with defaults in place of the config's values.
        val fresh = HashMap<String, String>(fields.size * 2)
        fields.forEach { fresh[it.key] = it.default }
        seedProfiles(ctx)
        val f = configFile(ctx, activeProfile(ctx) ?: DEFAULT_CONFIG)
        if (f.exists()) try {
            val p = Properties().apply { f.inputStream().use { load(it) } }
            for (field in fields) {
                val v = p.getProperty(field.key)?.trim() ?: continue
                if (validate(field, v) == null) fresh[field.key] = v
                else Log.w("FischMacro", "ignoring bad setting ${field.key}=$v")
            }
        } catch (e: Exception) {
            Log.e("FischMacro", "can't read settings", e)
        }
        values.putAll(fresh)   // every key is replaced; no window with defaults
    }

    /** Returns an error message, or null if [v] is valid for [field]. */
    fun validate(field: Field, v: String): String? = when (field.kind) {
        Kind.DECIMAL -> if (v.toFloatOrNull() == null) "${field.label}: needs a number like 0.5" else null
        Kind.NUMBER -> if (v.toLongOrNull() == null) "${field.label}: needs a whole number" else null
        Kind.CHOICE -> if (field.options.none { it.first == v }) "${field.label}: pick one of the options" else null
        Kind.TEXT -> when {
            (field.key == "fishColors" || field.key == "noteColors" || field.key == "barEdgeColor") && parseColors(v).isEmpty() -> "${field.label}: use e.g. 434B5B:20, 000000:12"
            field.key == "dualTracks" && v.split(",").let { p -> p.size != 4 || p.any { it.trim().toFloatOrNull() == null } } ->
                "${field.label}: four numbers, e.g. 0.122, 0.482, 0.518, 0.877"
            (field.key == "rhythmLanes" || field.key == "zodiacSlotsX") && v.split(",").any { it.trim().toFloatOrNull() == null } ->
                "${field.label}: use e.g. 0.303, 0.434, 0.566, 0.696"
            else -> null
        }
    }

    /**
     * Validates and saves into config [name] (the one the form was showing - not whatever is active
     * now: auto-pick may have switched configs while the form was open). Returns an error, or null.
     */
    fun save(ctx: Context, newValues: Map<String, String>, name: String = activeProfile(ctx) ?: DEFAULT_CONFIG): String? {
        for (field in fields) validate(field, newValues[field.key]?.trim() ?: "")?.let { return it }
        writeConfig(ctx, name, fields.associate { it.key to newValues.getValue(it.key).trim() })
        load(ctx)
        return null
    }

    /** Resets config [name] to that rod's preset (or plain defaults for your own configs). */
    fun resetToDefaults(ctx: Context, name: String = activeProfile(ctx) ?: DEFAULT_CONFIG) {
        writeConfig(ctx, name, presetValues(name))
        load(ctx)
    }

    // ------------------------------------------------------------------ configs
    // A config is a complete set of settings for one rod. The active config IS the settings:
    // switching config switches everything (colours, positions, reel tuning, minigame...).

    const val DEFAULT_CONFIG = "Default"

    /** Built-in rod presets: the values that differ from the normal-bar defaults. */
    private val PRESETS: Map<String, Map<String, String>> = mapOf(
        // Physics measured on a Pixel 9, 2026-12-02 (see tune/reel_sim.py).
        DEFAULT_CONFIG to DEFAULT_REEL,
        // Bright red bar; the fish line is dark red over it and dark grey above/below. Read on the bar's
        // middle row (0.819 was its rounded top edge); the fish check reaches 24 px up / 28 px down (15 px up
        // hit the track's red outline at row 888, 40 px down was past the pill, on grass); the track (52,48,40) isn't dark next to this bar, so
        // the dark-track check is off - the redness alone finds it (screenshot 2026-12-04, live run found
        // no reel at all). Measured pulse control like the other bar rods (was old bang-bang, release 1.5).
        // Red bar (196,62,62; two dark diagonal stripes ~21 px split it, so the part between them is read: centre
        // exact, width 0.146 vs 0.185) on a black track (23,23,23); the fish is the grey handle 434B5B (rows
        // 866-957). Red graffiti splats sit just outside the track ends (x <= 771, >= 1651), outside reelXStart/End.
        // From one screenshot, 2026-12-07. The record check: RecordWatch.
        "Record Breaker" to mapOf("rodNames" to "Record Breaker", "reelY" to "0.833", "barRedness" to "70",
            "barBrightness" to "600", "fishColors" to "434B5B:20", "fishCheckUp" to "0.025", "fishCheckDown" to "0.025",
            // steer where the user does (bottom left): the default (0.5, 0.5) is ON the record = an early tap = miss
            // lead 80: live run tune/record_breaker/rb_macro1 (lead 100): 0 misses, 5 Crit, 4 Hit - every Hit early
            "recordCheck" to "on", "recordLeadMs" to "80", "holdX" to "0.22", "holdY" to "0.90") + DEFAULT_REEL,
        "Tryhard" to mapOf("rodNames" to "Tryhard Rod", "fishColors" to "481416:30", "barRedness" to "30",
            "reelY" to "0.837", "trackDark" to "0", "fishCheckUp" to "0.0225", "fishCheckDown" to "0.026") + DEFAULT_REEL,
        // Wiki (user's screenshot 2026-12-04): "+100% bar movement speed"; a missed note costs -10% progress,
        // -10% progress speed, +50% fish speed (a catch only gives +3% / +5%); 7 in a row = Resonance (the fish
        // follows the bar). Measured on tune/pinion/pinion_base.log: hold +0.80, release -0.77 /s^2 (normal rods
        // 0.47/0.56). 5 of ~24 notes were missed, chasing only from 30% fallen with the old physics -> chase at
        // once (noteChaseFrom 0) with pulse control on the measured physics.
        "Pinion Aria" to mapOf("fishColors" to "91D8FE:10, 57EEFF:15, C996FC:12",
            "reelStyle" to "pulse", "accelHold" to "0.80", "accelRelease" to "0.77", "latency" to "0.10", "noteChaseFrom" to "0",
            "barBrightness" to "600", "noteChase" to "on", "barMode" to "edges", "barEdgeColor" to "B4ECFC:18",
            "reelXStart" to "0.315", "reelXEnd" to "0.685", "noteTop" to "0.10", "noteColors" to "D2C5FF:8",
            "rodNames" to "Pinion Aria"),
        "Rhythm rod" to mapOf("minigame" to "rhythm", "rodNames" to "Tranquility"),
        // Bright pink-white bar on a dark track, solid pink fish line (232,193,209) over and around it; read on
        // the bar's middle row (bar rows ~878-926); the line ends ~933, so the fish check reaches 27 px down (not 40).
        // Screenshot 2026-12-04.
        // Bright teal-green bar on a dark track (30,43,37), dark teal fish line (~28,78,64; it doesn't match the
        // track). Read on row 0.837; the line ends ~932, so the fish check reaches 27 px down. Screenshot 2026-12-04.
        "Requiem" to mapOf("rodNames" to "Requiem", "fishColors" to "1C4E40:30", "reelY" to "0.837", "fishCheckDown" to "0.025",
            "inputBonus" to "on", "inputBonusMs" to "225") + DEFAULT_REEL,
        // Guitar-neck track (black, light-grey frets brighter than the bar), grey metal bar (row 0.833, R+G+B ~400
        // vs track 30-50), fish = a silver dagger the same grey as the bar inside it: fishMode=blade (the only thin
        // thing that's blue-grey through the whole band from above the neck to below it; ReelReader.bladeFish).
        // Wiki: bar 40%, 1.3x bar speed (normal physics x1.3, not measured). Parries: ParryWatch.
        // Full-res hand-played clip tune/oppressor/opp_full.mp4, 2026-12-04.
        "Oppressor" to mapOf("rodNames" to "Oppressor", "reelY" to "0.833", "fishColors" to "7D8C9B:35",
            "fishCheckDown" to "0.025", "fishMode" to "blade", "reelStyle" to "pulse", "accelHold" to "0.61", "accelRelease" to "0.73",
            "latency" to "0.10", "parry" to "on", "holdX" to "0.5", "holdY" to "0.62"),
        // Light blue bar (179,221,245) on a dark track, solid black fish line: reads exactly like Default
        // (screenshot 2026-12-05: fish 0.500, bar 0.500, w 0.188). Own config for its name and tile.
        "Onirifalx" to mapOf("rodNames" to "Onirifalx") + DEFAULT_REEL,
        // 2026-12-09 screenshots, all on a dark track. Poseidon's Lance: white bar with a glowing blue middle (the
        // "highlighted middle": fish there = 35%/s impale, +2%), grey fish line 434B5B; Chrysalis: lilac bar, black
        // fish line - both read like Default (own configs for name and tile). Rainbow Cluster: very wide pastel bar,
        // WHITE fish line (234,234,234; rows 866-930, nothing else that white on the bar row).
        "Poseidon's Lance" to mapOf("rodNames" to "Poseidon's Lance") + DEFAULT_REEL,
        // Tan bread bar (246,202,150 / stripes 232,155,98) on a RED track (232,92,97: as bright as the bar, so the bar is
        // found by colour: barMode=warm, longest run - edges mode took a slash's orange debris as the bar's end), pale-pink fish pole (252,213,198; rows 866-932, taller than the track). Mastery:
        // bar +50% speed (physics x1.5, not measured), Chimera's Wrath slashes to dodge + the counterattack meter
        // (MiguWatch). Presses at (0.22, 0.90): the TAP box covers the middle of the screen. Hand video 2026-12-09.
        "MiguRod" to mapOf("rodNames" to "MiguRod", "reelY" to "0.833", "barMode" to "warm", "trackDark" to "0",
            "fishColors" to "FCD5C6:25", "fishCheckUp" to "0.025", "fishCheckDown" to "0.025",
            "reelStyle" to "pulse", "accelHold" to "0.70", "accelRelease" to "0.84", "latency" to "0.10",
            "holdX" to "0.22", "holdY" to "0.90", "miguWatch" to "on", "miguLeadMs" to "80"),
        // Bar white (241) with the fish inside, brown (~81,68,56; R+G+B ~205, below Default's 215, hence 150) with it
        // outside, on a near-black track (83-110); fish line 434B5B. From 40% progress the input is inverted (wiki;
        // hand video + touches 2026-12-09: presses moved the bar the normal way in 65-76% of frames at 20-35% progress,
        // the other way at 40-45%) and back to normal below it.
        "Dreambreaker" to mapOf("rodNames" to "Dreambreaker", "barBrightness" to "150", "flipAtProgress" to "0.4") + DEFAULT_REEL,
        "Chrysalis" to mapOf("rodNames" to "Chrysalis") + DEFAULT_REEL,
        // Light-grey bar (241) on a bright teal track (24,103,125: R+G+B ~252, above Default's 215, so Default reads
        // the whole track as the bar), cyan fish pill (41,202,245) sticking out above and below. From the wiki's
        // "Polaris UI" picture only (2026-12-10), not seen on the phone.
        // Yellow bar (255,216,93) on a brown wooden track (lit parts up to R+G+B ~390, above Default's 215), the usual dark
        // fish line 434B5B (rows ~865-930, so 27 px down, not 40). Hand video tune/lemonade/lem_hand2.mp4 (2026-12-11).
        // Holding squeezes the bar (narrower, slow drift) and builds lemonade drops; not used by the macro yet.
        "Lemonade Serenade" to mapOf("rodNames" to "Lemonade Serenade", "barBrightness" to "470", "reelY" to "0.833", "trackDark" to "0",
            "fishCheckDown" to "0.025") + DEFAULT_REEL,
        // A dark box (inside 65-93,40-58,30-45, like the track 72,62,51) with an outline that goes orange (253,148,73)
        // on the left to yellow (255,226,99) on the right: found by its edges on row 0.833. Fish = a darker line
        // (~52,32,26) through the box rows 880-920. Hand video tune/apollo/apollo_hand1.mp4 (2026-12-11). The charge
        // meter above the bar turns yellow when full; a press then with the fish in the bar gives +9% (the macro's
        // pulses press often, so this isn't handled on purpose yet).
        "Apollo's Sunshot" to mapOf("rodNames" to "Apollo's Sunshot", "reelY" to "0.833", "barMode" to "edges",
            "barEdgeColor" to "FD9449:40, FFE263:40", "fishColors" to "34201A:10", "fishCheckUp" to "0.015",
            "fishCheckDown" to "0.015", "trackDark" to "0") + DEFAULT_REEL,
        // See-through lavender bar (purple-left to white-right) on a see-through dark track: bright scenes make the
        // track as bright as the bar, so barMode=lavender (by colour). Fish line inside the bar ~(76,78,112), only the
        // bar's rows (880-920): read on row 0.839 (906), 18 px up / 12 px down: the fish was found in 90% of bar frames
        // there (84% on row 900; the red fishing line often crosses it around rows 900-905). Above the bar sits the charge meter (dark box, white fill). Hand video
        // tune/maelstrom/mael_hand2.mp4 (2026-12-11). Releasing above 80% charge with the fish in the bar = +15%
        // (not used by the macro yet).
        "Maelstrom" to mapOf("rodNames" to "Maelstrom", "reelY" to "0.839", "barMode" to "lavender", "trackDark" to "0",
            "fishColors" to "4C4E70:16", "fishCheckUp" to "0.0167", "fishCheckDown" to "0.011", "chargeRelease" to "on") + DEFAULT_REEL,
        "Polaris Serenade" to mapOf("rodNames" to "Polaris Serenade", "barBrightness" to "500", "fishColors" to "29CAF5:25",
            "fishCheckUp" to "0.012", "fishCheckDown" to "0.012") + DEFAULT_REEL,
        "Rainbow Cluster Rod" to mapOf("rodNames" to "Rainbow Cluster Rod", "fishColors" to "EAEAEA:12",
            "fishCheckUp" to "0.015") + DEFAULT_REEL,   // bar row 884: 16 px up = 868, 40 down = 924, inside the line
        // Bright green bar (R+G+B ~470-540 on row 0.833) with dark arrows on a green-lit track (155-250, above the
        // default 215), dark green fish line (~14,58,34; rows 868-934, so a short check: 27 px up, 19 down).
        // The arrows split the bright run: centre exact, width short. Screenshot 2026-12-08.
        "Noiseform" to mapOf("rodNames" to "Noiseform", "reelY" to "0.833", "barBrightness" to "400",
            "fishColors" to "0E3A22:16", "fishCheckUp" to "0.025", "fishCheckDown" to "0.018", "zones" to "on") + DEFAULT_REEL,
        // Small near-black bar (12-22) with white arrows on a see-through grey track (71,82,75); the fish line's core
        // is just as black (17,17,17), so it's only told apart above/below the bar (fish check 27 px up, 30 down).
        // Bar by darkness like Duskwire. The three black hearts are Dark Heart stacks (wiki: slashes while the fish is
        // in the bar build them; a snapped line uses one and resets progress to 20%) - nothing to do but keep it in.
        // Screenshot 2026-12-05.
        "Darkheart" to mapOf("rodNames" to "Darkheart", "reelY" to "0.833", "barMode" to "dark", "barBrightness" to "85",
            "trackDark" to "0", "fishColors" to "111111:12", "fishCheckUp" to "0.025", "fishCheckDown" to "0.028") + DEFAULT_REEL,
        "Fabulous Rod" to mapOf("rodNames" to "Fabulous Rod", "fishColors" to "E8C1D1:12", "reelY" to "0.833", "fishCheckDown" to "0.025") + DEFAULT_REEL,
        // Bar turns dim brown when the fish is outside it and lime when inside: found by either colour (edges
        // mode = extent of matching pixels). Fish core: dark over the track, olive over the bar. Short fish
        // check so it stays within the bar's height (2026-12-02 screenshots, calib/rods/).
        "Blade Of Glorp" to mapOf("rodNames" to "Blade Of Glorp", "reelY" to "0.833", "barMode" to "edges",
            "barEdgeColor" to "41361E:14, B9EB76:32", "fishColors" to "28312D:7, 566B3C:16",
            "fishCheckUp" to "0.012", "fishCheckDown" to "0.012", "fishRim" to "280", "laserPark" to "on") + DEFAULT_REEL,
        // Bright rainbow bar on a lighter-than-usual track (needs a higher brightness cut), fish = a purple
        // sword (2026-12-02 screenshot, calib/rods/).
        // Two skins, one config (the hotbar name is the same): Default skin = near-white bar on a LIGHT track,
        // white fish pill; Sanctuarium Lucis = yellow bar on a track of pale gold beads (brighter than the
        // bar!), slate fish. Bar = bright (>= 690) or yellow (redness >= 80); the dark-track check is off.
        // Default skin is read on row 899 (bar found arrow to arrow: centre exact, width ~0.15 of 0.21);
        // Lucis only on its bar's gold bottom outline, row 931 (the beads end above it) = reelYAlt.
        // Fish pills span y 866-932 on both; check 28 px up, 1 px down fits both rows (the fishing line
        // can cross the pill: in the Lucis shot it covers rows 896-902, so row 931 + 28 up = 903 misses it;
        // rows 931-932 read Lucis right, 933 is below the bar).
        // (2026-12-02 screenshots, calib/rods/Screenshot_20261202-2143*.)
        "Masterline Rod" to mapOf("rodNames" to "Masterline Rod", "reelY" to "0.8324", "reelYAlt" to "0.8625",
            "barMode" to "pale", "barBrightness" to "245", "biteTimeoutS" to "6", "barRedness" to "80", "trackDark" to "0", "fishColors" to "FFFFFF:6, 434B5B:20",
            "fishCheckUp" to "0.026", "fishCheckDown" to "0.001",
            // Mastery copies 1-3 owned rods' passives every 5 min (wiki): run their watchers too. Tested on both skins'
            // videos: no laser/record trigger and no zone target during reels. Parry stays off: its marker search
            // finds "brackets" all over the pale track (25 false starts). Steer off the record, like Record Breaker.
            "laserPark" to "on", "zones" to "on", "recordCheck" to "on", "recordLeadMs" to "80", "holdX" to "0.22", "holdY" to "0.90") + DEFAULT_REEL,
        // Black bar (grey -> black gradient, only ~0.054 wide) on a see-through dark track (R+G+B ~103-110),
        // white fish line with a music note. Bar = R+G+B <= 85, which skips the bar's grey left end: the centre
        // reads ~0.004 right, corrected by bias (2026-12-02 screenshot, calib/rods/Screenshot_20261202-221649).
        "Duskwire" to mapOf("rodNames" to "Duskwire", "reelY" to "0.833", "barMode" to "dark", "barBrightness" to "85",
            "trackDark" to "0", "fishColors" to "FFFFFF:6", "fishCheckDown" to "0.025", "bias" to "-0.004") + DEFAULT_REEL,
        "Castbound" to mapOf("rodNames" to "Castbound", "reelY" to "0.824", "barBrightness" to "450",
            "fishColors" to "551A9C:28") + DEFAULT_REEL,
        // Dark purple bar with a violet border (found by the border), fish = a pill with a gold outline;
        // read just above the sparkle that crosses the fish (2026-12-02 screenshot, calib/rods/).
        "Astraeus Serenade" to mapOf("rodNames" to "Astraeus Serenade", "reelY" to "0.821", "barMode" to "edges",
            "barEdgeColor" to "453370:16", "fishColors" to "9D8A6C:16") + DEFAULT_REEL,
        // Two bars side by side, each pushed by holding its half (2026-12-02 recording, tune/waraxe/).
        "Bellona's Waraxe" to mapOf("minigame" to "dual", "rodNames" to "Bellona's Waraxe", "reelY" to "0.833",
            "fishCheckDown" to "0.025") + DEFAULT_REEL,
        // Dark purple bar: your bar (84,72,161) is lighter than the track (40,38,116) only in its middle
        // rows, and the black fish line is short (2026-12-02 screenshot, tune/lullaby/user_shot.png).
        "Halibut Harpoon" to mapOf("rodNames" to "Halibut Harpoon", "reelY" to "0.828", "barMode" to "edges",
            "barEdgeColor" to "5448A1:18", "fishColors" to "000000:25", "fishCheckUp" to "0.010", "fishCheckDown" to "0.025",
            // Video 2026-12-03 (11 reels): longest mid-reel dropout 142 ms, and Fisch is idle 0.15 s after the
            // reel closes, so "reel over" 700 ms (was 1500) and the after-catch pause 1000 ms (was 2000).
            "lostMs" to "700", "afterCatchMs" to "1000") + DEFAULT_REEL + HARPOON_MARK,
        "Lullaby Rod" to mapOf("minigame" to "clock", "rodNames" to "Lullaby"),
        // Its reel bar (after the puzzle times out) sits lower, with a see-through fish marker.
        "Stellarwave Melody" to mapOf("minigame" to "zodiac", "rodNames" to "Stellarwave Melody", "reelY" to "0.8796", "reelXStart" to "0.277",
            "reelXEnd" to "0.724", "barMode" to "edges", "barEdgeColor" to "5A507C:14", "fishMode" to "contrast"),
    )

    /** Harpoon: a blinking blue "!" above the bar shows where to hold the bar to gain progress (chased like
     * Pinion Aria's notes; remembered 800 ms through the blinking). Colour from the 2026-12-02 screenshot. */
    private val HARPOON_MARK get() = mapOf("noteChase" to "on", "noteColors" to "344BDF:22", "noteTop" to "0.74",
        "noteBottom" to "0.80", "noteChaseFrom" to "0", "noteMemoryMs" to "800")

    private val DEFAULT_REEL get() = mapOf("reelStyle" to "pulse", "accelHold" to "0.47", "accelRelease" to "0.56", "latency" to "0.10")

    private fun presetValues(name: String): Map<String, String> {
        val over = PRESETS[name] ?: emptyMap()
        return fields.associate { it.key to (over[it.key] ?: it.default) }
    }

    /** Tests only: use this folder instead of the app's files folder (SettingsMigrationTest). */
    internal var baseDirOverride: File? = null
    private fun baseDir(ctx: Context): File? = baseDirOverride ?: ctx.getExternalFilesDir(null)

    internal fun profilesDir(ctx: Context) = File(baseDir(ctx), "profiles").apply { mkdirs() }
    private fun configFile(ctx: Context, name: String) = File(profilesDir(ctx), "${cleanName(name)}.properties")
    private fun activeFile(ctx: Context) = File(baseDir(ctx), "active_profile.txt")

    /** Writes a complete config (every setting) - nothing is left to fall back to another rod's values. */
    private fun writeConfig(ctx: Context, name: String, vals: Map<String, String>) {
        val p = Properties()
        fields.forEach { p.setProperty(it.key, vals[it.key] ?: it.default) }
        configFile(ctx, name).outputStream().use { p.store(it, "Lunar Macro config: $name") }
    }

    /** Reads a config, filling any missing setting with the defaults. */
    private fun readConfig(ctx: Context, name: String): Map<String, String> {
        val out = fields.associate { it.key to it.default }.toMutableMap()
        val f = configFile(ctx, name)
        if (f.exists()) runCatching {
            val p = Properties().apply { f.inputStream().use { load(it) } }
            fields.forEach { fld -> p.getProperty(fld.key)?.trim()?.let { v -> if (validate(fld, v) == null) out[fld.key] = v } }
        }
        return out
    }

    private fun advancedFile(ctx: Context) = File(baseDir(ctx), "show_advanced.txt")
    fun showAdvanced(ctx: Context) = advancedFile(ctx).exists()
    fun setShowAdvanced(ctx: Context, on: Boolean) { if (on) advancedFile(ctx).writeText("1") else advancedFile(ctx).delete() }

    fun cleanName(name: String) = name.trim().replace(Regex("[^A-Za-z0-9 _-]"), "").take(30)

    /** Profile names, most recently used/saved first. */
    fun profileNames(ctx: Context): List<String> {
        seedProfiles(ctx)
        return profilesDir(ctx).listFiles { f -> f.name.endsWith(".properties") }
            ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name.lowercase() })
            ?.map { it.name.removeSuffix(".properties") } ?: emptyList()
    }

    /** The active config's name (never null: falls back to Default). */
    fun activeProfile(ctx: Context): String? {
        val n = activeFile(ctx).takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }
        return if (n != null && configFile(ctx, n).exists()) n else DEFAULT_CONFIG
    }

    /** Saves [newValues] as config [name] and makes it active. Returns an error or null. */
    fun saveProfile(ctx: Context, name: String, newValues: Map<String, String>): String? {
        val n = cleanName(name)
        if (n.isEmpty()) return "Type a config name first"
        for (field in fields) validate(field, newValues[field.key]?.trim() ?: "")?.let { return it }
        writeConfig(ctx, n, fields.associate { it.key to newValues.getValue(it.key).trim() })
        activeFile(ctx).writeText(n)
        load(ctx)
        return null
    }

    /** Switches to config [name]: every setting changes to that config's values. */
    fun loadProfile(ctx: Context, name: String): String? {
        val f = configFile(ctx, name)
        if (!f.exists()) return "Config not found"
        writeConfig(ctx, name, readConfig(ctx, name))   // make it complete
        f.setLastModified(System.currentTimeMillis())   // "recently used" ordering
        activeFile(ctx).writeText(cleanName(name))
        load(ctx)
        return null
    }

    fun isDefaultConfig(name: String) = cleanName(name) == DEFAULT_CONFIG

    /** Built-in configs whose special handling isn't settled yet (shown as "Experimental" in the gallery).
     *  Requiem: the fast taps on the fish (wiki +5% per input) work, but the right speed is still open. */
    private val EXPERIMENTAL = setOf("Requiem", "Oppressor")
    fun isExperimental(name: String) = cleanName(name) in EXPERIMENTAL

    // ---- auto-pick the config from the rod name in the hotbar (app-wide switch, on by default)
    private fun autoOffFile(ctx: Context) = File(baseDir(ctx), "auto_config_off.txt")
    fun autoConfig(ctx: Context) = !autoOffFile(ctx).exists()
    fun setAutoConfig(ctx: Context, on: Boolean) { if (on) autoOffFile(ctx).delete() else autoOffFile(ctx).writeText("1") }

    // ---- quick cast (app-wide, off by default): just tap instead of holding for a Perfect cast
    private fun quickCastFile(ctx: Context) = File(baseDir(ctx), "quick_cast.txt")
    fun quickCast(ctx: Context) = quickCastFile(ctx).exists()
    fun setQuickCast(ctx: Context, on: Boolean) { if (on) quickCastFile(ctx).writeText("1") else quickCastFile(ctx).delete() }

    private fun squash(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** True if [key] occurs somewhere in [text] with at most [maxEdits] letter edits (Sellers' algorithm). */
    internal fun approxContains(text: String, key: String, maxEdits: Int): Boolean {
        var prev = IntArray(text.length + 1)                       // row 0: a match may start anywhere
        for (i in 1..key.length) {
            val cur = IntArray(text.length + 1); cur[0] = i
            for (j in 1..text.length) {
                val sub = prev[j - 1] + if (key[i - 1] == text[j - 1]) 0 else 1
                cur[j] = minOf(sub, prev[j] + 1, cur[j - 1] + 1)
            }
            prev = cur
        }
        return prev.min() <= maxEdits
    }

    /**
     * The config whose rod name appears in [slotText] (OCR of the selected hotbar slot, which may add
     * words like "Herculean Invincible"). Longest name wins; null if none matches.
     */
    fun configForRod(ctx: Context, slotText: String): String? {
        val text = squash(slotText)
        if (text.isEmpty()) return null
        val words = slotText.lowercase().replace("'", "").replace("’", "").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        var best: String? = null; var bestLen = 0
        for (n in profileNames(ctx)) {
            for (rod in readConfig(ctx, n)["rodNames"].orEmpty().split(",")) {
                val key = squash(rod)
                if (key.length < 4 || key.length <= bestLen) continue
                // Exact (ignoring spaces, so names wrapped over two lines still match), or every word of
                // the name starts a word in the slot ("Pinion Aria" matches "Pinion's Aria").
                val keyWords = rod.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
                val byWords = keyWords.isNotEmpty() && keyWords.all { kw -> words.any { it.startsWith(kw) } }
                // OCR makes small mistakes ("Halibut LHarpoon", live 2026-12-03, which switched to Default):
                // also accept the name with up to 1 wrong/missing/extra letter per 7.
                val fuzzy = key.length >= 7 && approxContains(text, key, key.length / 7)
                // Word by word: each word of 4+ letters may be 1 letter off ("Blade Of ao Slorp", live
                // 2026-12-04: one wrong letter in a short word is more than the per-7 rule allows).
                val byFuzzyWords = keyWords.any { it.length >= 4 } && keyWords.all { kw ->
                    if (kw.length < 4) words.any { it.startsWith(kw) }
                    else words.any { abs(it.length - kw.length) <= 1 && approxContains(it, kw, 1) }
                }
                if (text.contains(key) || byWords || fuzzy || byFuzzyWords) { best = n; bestLen = key.length }
            }
        }
        return best
    }

    /** Human label of the minigame a config plays, e.g. "Reel bar". */
    fun configMinigame(ctx: Context, name: String): String {
        val v = readConfig(ctx, name)["minigame"]
        return fields.first { it.key == "minigame" }.options.firstOrNull { it.first == v }?.second ?: "Reel bar"
    }

    /** The in-game rod names a config is picked for (its "Rod name in game" setting). */
    fun rodNamesOf(ctx: Context, name: String): List<String> =
        readConfig(ctx, name)["rodNames"].orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun deleteProfile(ctx: Context, name: String) {
        if (isDefaultConfig(name)) return            // Default can't be deleted
        configFile(ctx, name).delete()
        if (activeFile(ctx).takeIf { it.exists() }?.readText()?.trim() == cleanName(name)) activeFile(ctx).writeText(DEFAULT_CONFIG)
    }

    /** Creates the built-in configs on first run, and upgrades configs from older versions. */
    private fun seedProfiles(ctx: Context) {
        val dir = profilesDir(ctx)
        val v2 = File(dir, ".configs_v2")
        if (v2.exists()) {
            if (!configFile(ctx, DEFAULT_CONFIG).exists()) writeConfig(ctx, DEFAULT_CONFIG, presetValues(DEFAULT_CONFIG))
            // v43: Maelstrom charges and lets go (ChargeWatch); its config may already exist from v42.
            val v43 = File(dir, ".configs_v43")
            if (!v43.exists()) {
                if (configFile(ctx, "Maelstrom").exists()) {
                    val cur = readConfig(ctx, "Maelstrom").toMutableMap()
                    if (cur["chargeRelease"] == null || cur["chargeRelease"] == "off") { cur["chargeRelease"] = "on"; writeConfig(ctx, "Maelstrom", cur) }
                }
                v43.writeText("1")
            }
            // v42: Lemonade Serenade, Apollo's Sunshot and Maelstrom configs.
            val v42 = File(dir, ".configs_v42")
            if (!v42.exists()) {
                for (n in listOf("Lemonade Serenade", "Apollo's Sunshot", "Maelstrom"))
                    if (!configFile(ctx, n).exists()) writeConfig(ctx, n, presetValues(n))
                v42.writeText("1")
            }
            // v41: the Polaris Serenade config.
            val v41 = File(dir, ".configs_v41")
            if (!v41.exists()) {
                if (!configFile(ctx, "Polaris Serenade").exists()) writeConfig(ctx, "Polaris Serenade", presetValues("Polaris Serenade"))
                v41.writeText("1")
            }
            // v40: the MiguRod config.
            val v40 = File(dir, ".configs_v40")
            if (!v40.exists()) {
                if (!configFile(ctx, "MiguRod").exists()) writeConfig(ctx, "MiguRod", presetValues("MiguRod"))
                v40.writeText("1")
            }
            // v39: the Dreambreaker config.
            val v39 = File(dir, ".configs_v39")
            if (!v39.exists()) {
                if (!configFile(ctx, "Dreambreaker").exists()) writeConfig(ctx, "Dreambreaker", presetValues("Dreambreaker"))
                v39.writeText("1")
            }
            // v38: Poseidon's Lance, Chrysalis and Rainbow Cluster Rod configs.
            val v38 = File(dir, ".configs_v38")
            if (!v38.exists()) {
                for (n in listOf("Poseidon's Lance", "Chrysalis", "Rainbow Cluster Rod"))
                    if (!configFile(ctx, n).exists()) writeConfig(ctx, n, presetValues(n))
                v38.writeText("1")
            }
            // v37: Masterline's mastery copies other rods' passives - their watchers on, press off the record.
            val v37 = File(dir, ".configs_v37")
            if (!v37.exists()) {
                if (configFile(ctx, "Masterline Rod").exists()) {
                    val cur = readConfig(ctx, "Masterline Rod").toMutableMap()
                    for (k in listOf("laserPark", "zones", "recordCheck")) if (cur[k] != "on") cur[k] = "on"
                    if (cur["recordLeadMs"] == null || cur["recordLeadMs"] == "100") cur["recordLeadMs"] = "80"
                    if ((cur["holdX"] ?: "0.5") == "0.5" && (cur["holdY"] ?: "0.5") == "0.5") { cur["holdX"] = "0.22"; cur["holdY"] = "0.90" }
                    writeConfig(ctx, "Masterline Rod", cur)
                }
                v37.writeText("1")
            }
            // v36: the Noiseform config.
            val v36 = File(dir, ".configs_v36")
            if (!v36.exists()) {
                if (!configFile(ctx, "Noiseform").exists()) writeConfig(ctx, "Noiseform", presetValues("Noiseform"))
                v36.writeText("1")
            }
            // v35: Record Breaker taps 20 ms later (its Hits at lead 100 all landed before the yellow).
            val v35 = File(dir, ".configs_v35")
            if (!v35.exists()) {
                if (configFile(ctx, "Record Breaker").exists()) {
                    val cur = readConfig(ctx, "Record Breaker").toMutableMap()
                    if (cur["recordLeadMs"] == "100") { cur["recordLeadMs"] = "80"; writeConfig(ctx, "Record Breaker", cur) }
                }
                v35.writeText("1")
            }
            // v34: the Record Breaker config.
            val v34 = File(dir, ".configs_v34")
            if (!v34.exists()) {
                if (!configFile(ctx, "Record Breaker").exists()) writeConfig(ctx, "Record Breaker", presetValues("Record Breaker"))
                v34.writeText("1")
            }
            // v33: Masterline recasts after 6 s, and its default skin is read by "pale" pixels (cream->cyan bar on a light-grey track; R+G+B
            // missed the cream end, so the bar read 0.15 wide instead of 0.21). Only if still at the old values.
            val v33 = File(dir, ".configs_v33")
            if (!v33.exists()) {
                if (configFile(ctx, "Masterline Rod").exists()) {
                    val cur = readConfig(ctx, "Masterline Rod").toMutableMap()
                    if (cur["barMode"] == "brightness" && cur["barBrightness"] == "690") {
                        cur["barMode"] = "pale"; cur["barBrightness"] = "245"
                    }
                    // Masterline bites on its own 1.6-1.9 s after a cast (no SHAKE). A cast sent during a catch
                    // animation is swallowed, and the old 30 s timeout then stood still for 31 s (ml1.mp4).
                    if (cur["biteTimeoutS"] == "30") cur["biteTimeoutS"] = "6"
                    writeConfig(ctx, "Masterline Rod", cur)
                }
                v33.writeText("1")
            }
            // v32: the Darkheart config.
            val v32 = File(dir, ".configs_v32")
            if (!v32.exists()) {
                if (!configFile(ctx, "Darkheart").exists()) writeConfig(ctx, "Darkheart", presetValues("Darkheart"))
                v32.writeText("1")
            }
            // v31: the Onirifalx config.
            val v31 = File(dir, ".configs_v31")
            if (!v31.exists()) {
                if (!configFile(ctx, "Onirifalx").exists()) writeConfig(ctx, "Onirifalx", presetValues("Onirifalx"))
                v31.writeText("1")
            }
            // v30: (0.78, 0.88) didn't move the bar at all (live 2026-12-05: holds, bar still): press just below the
            // TAP HERE box instead (it ends at y 0.52), only if still at the v29 spot.
            val v30 = File(dir, ".configs_v30")
            if (!v30.exists()) {
                if (configFile(ctx, "Oppressor").exists()) {
                    val cur = readConfig(ctx, "Oppressor").toMutableMap()
                    if (cur["holdX"] == "0.78" && cur["holdY"] == "0.88") { cur["holdX"] = "0.5"; cur["holdY"] = "0.62"; writeConfig(ctx, "Oppressor", cur) }
                }
                v30.writeText("1")
            }
            // v29: Oppressor presses outside the TAP HERE box, only if still at the middle (now straight to v30's spot).
            val v29 = File(dir, ".configs_v29")
            if (!v29.exists()) {
                if (configFile(ctx, "Oppressor").exists()) {
                    val cur = readConfig(ctx, "Oppressor").toMutableMap()
                    if (cur["holdX"] == "0.5" && cur["holdY"] == "0.5") { cur["holdX"] = "0.5"; cur["holdY"] = "0.62"; writeConfig(ctx, "Oppressor", cur) }
                }
                v29.writeText("1")
            }
            // v28: the Oppressor config (with parries).
            val v28 = File(dir, ".configs_v28")
            if (!v28.exists()) {
                if (!configFile(ctx, "Oppressor").exists()) writeConfig(ctx, "Oppressor", presetValues("Oppressor"))
                v28.writeText("1")
            }
            // v27: Requiem taps at the user's own rhythm (hand-played video 2026-12-04: hold ~210 ms, release
            // ~240 ms, one tap per ~0.45 s) = 225 ms per press and release; only if still at 50 or 100.
            val v27 = File(dir, ".configs_v27")
            if (!v27.exists()) {
                if (configFile(ctx, "Requiem").exists()) {
                    val cur = readConfig(ctx, "Requiem").toMutableMap()
                    if (cur["inputBonusMs"] == "50" || cur["inputBonusMs"] == "100") { cur["inputBonusMs"] = "225"; writeConfig(ctx, "Requiem", cur) }
                }
                v27.writeText("1")
            }
            // v26: Requiem's fast taps slowed to 100 ms (user: 50 ms was too fast), only if still at 50.
            val v26 = File(dir, ".configs_v26")
            if (!v26.exists()) {
                if (configFile(ctx, "Requiem").exists()) {
                    val cur = readConfig(ctx, "Requiem").toMutableMap()
                    if (cur["inputBonusMs"] == "50") { cur["inputBonusMs"] = "100"; writeConfig(ctx, "Requiem", cur) }
                }
                v26.writeText("1")
            }
            // v25: Requiem gets fast taps on the fish (wiki: +5% progress per press/release start and end).
            val v25 = File(dir, ".configs_v25")
            if (!v25.exists()) {
                if (configFile(ctx, "Requiem").exists()) {
                    val cur = readConfig(ctx, "Requiem").toMutableMap()
                    if (cur["inputBonus"] != "on") { cur["inputBonus"] = "on"; writeConfig(ctx, "Requiem", cur) }   // new setting
                }
                v25.writeText("1")
            }
            // v24: the Requiem config.
            val v24 = File(dir, ".configs_v24")
            if (!v24.exists()) {
                if (!configFile(ctx, "Requiem").exists()) writeConfig(ctx, "Requiem", presetValues("Requiem"))
                v24.writeText("1")
            }
            // v23: the Fabulous Rod config.
            val v23 = File(dir, ".configs_v23")
            if (!v23.exists()) {
                if (!configFile(ctx, "Fabulous Rod").exists()) writeConfig(ctx, "Fabulous Rod", presetValues("Fabulous Rod"))
                v23.writeText("1")
            }
            // v22: Pinion Aria: measured (faster) physics + pulse control, and chase notes as soon as they're seen.
            val v22 = File(dir, ".configs_v22")
            if (!v22.exists()) {
                if (configFile(ctx, "Pinion Aria").exists()) {
                    val cur = readConfig(ctx, "Pinion Aria").toMutableMap()
                    if (cur["reelStyle"] == "hold" && cur["accelRelease"] == "1.5") {
                        cur["reelStyle"] = "pulse"; cur["accelHold"] = "0.80"; cur["accelRelease"] = "0.77"; cur["latency"] = "0.10"
                    }
                    if (cur["noteChaseFrom"] == "0.3") cur["noteChaseFrom"] = "0"
                    writeConfig(ctx, "Pinion Aria", cur)
                }
                v22.writeText("1")
            }
            // v21: Tryhard reads its bar again (row + dark-track check) and gets the measured pulse control.
            // Only values still at the old defaults are changed.
            val v21 = File(dir, ".configs_v21")
            if (!v21.exists()) {
                if (configFile(ctx, "Tryhard").exists()) {
                    val cur = readConfig(ctx, "Tryhard").toMutableMap()
                    if (cur["reelY"] == "0.819") cur["reelY"] = "0.837"
                    if (cur["trackDark"] == "0.7") cur["trackDark"] = "0"
                    if (cur["fishCheckUp"] == "0.014") cur["fishCheckUp"] = "0.0225"
                    if (cur["fishCheckDown"] == "0.037") cur["fishCheckDown"] = "0.026"
                    if (cur["reelStyle"] == "hold" && cur["accelRelease"] == "1.5") DEFAULT_REEL.forEach { (k, v) -> cur[k] = v }
                    writeConfig(ctx, "Tryhard", cur)
                }
                v21.writeText("1")
            }
            // v20: Blade Of Glorp parks the bar during its laser warning (video + wiki 2026-12-04).
            val v20 = File(dir, ".configs_v20")
            if (!v20.exists()) {
                if (configFile(ctx, "Blade Of Glorp").exists()) {
                    val cur = readConfig(ctx, "Blade Of Glorp").toMutableMap()
                    // new setting: nobody can have chosen it yet (readConfig fills in "off")
                    if (cur["laserPark"] != "on") { cur["laserPark"] = "on"; writeConfig(ctx, "Blade Of Glorp", cur) }
                }
                v20.writeText("1")
            }
            // v19: the Tryhard config gets its rod name (Tryhard Rod), so auto-pick can choose it.
            val v19 = File(dir, ".configs_v19")
            if (!v19.exists()) {
                if (configFile(ctx, "Tryhard").exists()) {
                    val cur = readConfig(ctx, "Tryhard").toMutableMap()
                    if (cur["rodNames"].isNullOrBlank()) { cur["rodNames"] = "Tryhard Rod"; writeConfig(ctx, "Tryhard", cur) }
                }
                v19.writeText("1")
            }
            // v18: Halibut Harpoon ends reels sooner (video 2026-12-03), only if still at the old defaults.
            val v18 = File(dir, ".configs_v18")
            if (!v18.exists()) {
                if (configFile(ctx, "Halibut Harpoon").exists()) {
                    val cur = readConfig(ctx, "Halibut Harpoon").toMutableMap()
                    var changed = false
                    if (cur["lostMs"] == "1500") { cur["lostMs"] = "700"; changed = true }
                    if (cur["afterCatchMs"] == "2000") { cur["afterCatchMs"] = "1000"; changed = true }
                    if (changed) writeConfig(ctx, "Halibut Harpoon", cur)
                }
                v18.writeText("1")
            }
            // v17: the Duskwire config.
            val v17 = File(dir, ".configs_v17")
            if (!v17.exists()) {
                if (!configFile(ctx, "Duskwire").exists()) writeConfig(ctx, "Duskwire", presetValues("Duskwire"))
                v17.writeText("1")
            }
            // v16: the Masterline Rod config.
            val v16 = File(dir, ".configs_v16")
            if (!v16.exists()) {
                if (!configFile(ctx, "Masterline Rod").exists()) writeConfig(ctx, "Masterline Rod", presetValues("Masterline Rod"))
                v16.writeText("1")
            }
            // v15: smart bar tracking on for every config (tried live 2026-12-02; it was only just added,
            // so "classic" here was never a user's choice).
            val v15 = File(dir, ".configs_v15")
            if (!v15.exists()) {
                profilesDir(ctx).listFiles { f -> f.name.endsWith(".properties") }?.forEach { f ->
                    val name = f.name.removeSuffix(".properties")
                    val cur = readConfig(ctx, name).toMutableMap()
                    if (cur["barTracking"] != "smart") { cur["barTracking"] = "smart"; writeConfig(ctx, name, cur) }
                }
                v15.writeText("1")
            }
            // v14: Blade Of Glorp's fish needs a bright edge (dark scenery through the track looked like the fish).
            val v14 = File(dir, ".configs_v14")
            if (!v14.exists()) {
                if (configFile(ctx, "Blade Of Glorp").exists()) {
                    val cur = readConfig(ctx, "Blade Of Glorp").toMutableMap()
                    if (cur["fishRim"] == "0") { cur["fishRim"] = "280"; writeConfig(ctx, "Blade Of Glorp", cur) }
                }
                v14.writeText("1")
            }
            // v13: the Blade Of Glorp config.
            val v13 = File(dir, ".configs_v13")
            if (!v13.exists()) {
                if (!configFile(ctx, "Blade Of Glorp").exists()) writeConfig(ctx, "Blade Of Glorp", presetValues("Blade Of Glorp"))
                v13.writeText("1")
            }
            // v12: the Castbound config.
            val v12 = File(dir, ".configs_v12")
            if (!v12.exists()) {
                if (!configFile(ctx, "Castbound").exists()) writeConfig(ctx, "Castbound", presetValues("Castbound"))
                v12.writeText("1")
            }
            // v11: the Astraeus Serenade config.
            val v11 = File(dir, ".configs_v11")
            if (!v11.exists()) {
                if (!configFile(ctx, "Astraeus Serenade").exists()) writeConfig(ctx, "Astraeus Serenade", presetValues("Astraeus Serenade"))
                v11.writeText("1")
            }
            // v10: the Bellona's Waraxe config (two bars).
            val v10 = File(dir, ".configs_v10")
            if (!v10.exists()) {
                if (!configFile(ctx, "Bellona's Waraxe").exists()) writeConfig(ctx, "Bellona's Waraxe", presetValues("Bellona's Waraxe"))
                v10.writeText("1")
            }
            // v9: the Halibut Harpoon config chases its blinking "!" marker.
            val v9 = File(dir, ".configs_v9")
            if (!v9.exists()) {
                if (configFile(ctx, "Halibut Harpoon").exists()) {
                    val cur = readConfig(ctx, "Halibut Harpoon").toMutableMap()
                    if (cur["noteChase"] == "off") { HARPOON_MARK.forEach { (k, v) -> cur[k] = v }; writeConfig(ctx, "Halibut Harpoon", cur) }
                }
                v9.writeText("1")
            }
            // v8: the Halibut Harpoon config also gets Default's reel control (steady pulses, measured physics).
            val v8 = File(dir, ".configs_v8")
            if (!v8.exists()) {
                if (configFile(ctx, "Halibut Harpoon").exists()) {
                    val cur = readConfig(ctx, "Halibut Harpoon").toMutableMap()
                    if (cur["reelStyle"] == "hold" && cur["accelRelease"] == "1.5") { DEFAULT_REEL.forEach { (k, v) -> cur[k] = v }; writeConfig(ctx, "Halibut Harpoon", cur) }
                }
                v8.writeText("1")
            }
            // v7: the Halibut Harpoon config.
            val v7 = File(dir, ".configs_v7")
            if (!v7.exists()) {
                if (!configFile(ctx, "Halibut Harpoon").exists()) writeConfig(ctx, "Halibut Harpoon", presetValues("Halibut Harpoon"))
                v7.writeText("1")
            }
            // v6: Default uses steady pulses and the measured bar physics (only where the reel
            // tuning is still the old default or the values pushed over adb while measuring).
            val v6 = File(dir, ".configs_v6")
            if (!v6.exists()) {
                if (configFile(ctx, DEFAULT_CONFIG).exists()) {
                    val cur = readConfig(ctx, DEFAULT_CONFIG).toMutableMap()
                    val tuning = listOf(cur["accelHold"], cur["accelRelease"], cur["latency"])
                    if (tuning == listOf("0.6", "1.5", "0.05") || tuning == listOf("0.47", "0.56", "0.08")) {
                        DEFAULT_REEL.forEach { (k, v) -> cur[k] = v }
                        writeConfig(ctx, DEFAULT_CONFIG, cur)
                    }
                }
                v6.writeText("1")
            }
            // v5: rod names for auto-pick, on the built-in configs that don't have one yet.
            val v5 = File(dir, ".configs_v5")
            if (!v5.exists()) {
                for ((name, over) in PRESETS) {
                    val rn = over["rodNames"] ?: continue
                    if (!configFile(ctx, name).exists()) continue
                    val cur = readConfig(ctx, name).toMutableMap()
                    if (cur["rodNames"].isNullOrBlank()) { cur["rodNames"] = rn; writeConfig(ctx, name, cur) }
                }
                v5.writeText("1")
            }
            // v4: the Lullaby rod config.
            val v4 = File(dir, ".configs_v4")
            if (!v4.exists()) {
                if (!configFile(ctx, "Lullaby Rod").exists()) writeConfig(ctx, "Lullaby Rod", presetValues("Lullaby Rod"))
                v4.writeText("1")
            }
            // v3: Stellarwave's own reel-bar settings.
            val v3 = File(dir, ".configs_v3")
            if (!v3.exists()) {
                val name = "Stellarwave Melody"
                if (configFile(ctx, name).exists()) {
                    val cur = readConfig(ctx, name).toMutableMap()
                    PRESETS.getValue(name).forEach { (k, v) -> cur[k] = v }
                    writeConfig(ctx, name, cur)
                }
                v3.writeText("1")
            }
            return
        }
        val fresh = dir.listFiles { f -> f.name.endsWith(".properties") }.isNullOrEmpty()
        // "Normal rod" becomes "Default".
        val normal = configFile(ctx, "Normal rod")
        if (normal.exists() && !configFile(ctx, DEFAULT_CONFIG).exists()) normal.renameTo(configFile(ctx, DEFAULT_CONFIG))
        if (activeFile(ctx).takeIf { it.exists() }?.readText()?.trim() == "Normal rod") activeFile(ctx).writeText(DEFAULT_CONFIG)
        // Built-in configs: create missing ones (fresh install) or bring old ones up to date.
        for ((name, over) in PRESETS) {
            val f = configFile(ctx, name)
            if (!f.exists()) {
                if (fresh || name == DEFAULT_CONFIG) writeConfig(ctx, name, presetValues(name))
                continue
            }
            // Old config: keep the user's values, but the rod-specific keys come from the preset, and
            // the normal-bar config no longer carries the Tryhard red.
            val cur = readConfig(ctx, name).toMutableMap()
            over.forEach { (k, v) -> cur[k] = v }
            if (name == DEFAULT_CONFIG) {
                cur["fishColors"] = fields.first { it.key == "fishColors" }.default
                cur["barRedness"] = fields.first { it.key == "barRedness" }.default
            }
            writeConfig(ctx, name, cur)
        }
        // Every other (user) config: make it complete.
        dir.listFiles { f -> f.name.endsWith(".properties") }?.forEach { f ->
            val n = f.name.removeSuffix(".properties")
            if (n !in PRESETS) writeConfig(ctx, n, readConfig(ctx, n))
        }
        v2.writeText("1")
        File(dir, ".configs_v3").writeText("1")
        File(dir, ".configs_v4").writeText("1")
        File(dir, ".configs_v5").writeText("1")
        File(dir, ".configs_v6").writeText("1")
        File(dir, ".configs_v7").writeText("1")
        File(dir, ".configs_v8").writeText("1")
        File(dir, ".configs_v9").writeText("1")
        File(dir, ".configs_v10").writeText("1")
        File(dir, ".configs_v11").writeText("1")
        File(dir, ".configs_v12").writeText("1")
        File(dir, ".configs_v13").writeText("1")
        File(dir, ".configs_v14").writeText("1")
        File(dir, ".configs_v15").writeText("1")
        File(dir, ".configs_v16").writeText("1")
        File(dir, ".configs_v17").writeText("1")
        File(dir, ".configs_v18").writeText("1")
        File(dir, ".configs_v19").writeText("1")
        File(dir, ".configs_v20").writeText("1")
        File(dir, ".configs_v21").writeText("1")
        File(dir, ".configs_v22").writeText("1")
        File(dir, ".configs_v23").writeText("1")
        File(dir, ".configs_v24").writeText("1")
        File(dir, ".configs_v25").writeText("1")
        File(dir, ".configs_v26").writeText("1")
        File(dir, ".configs_v27").writeText("1")
        File(dir, ".configs_v28").writeText("1")
        File(dir, ".configs_v29").writeText("1")
        File(dir, ".configs_v30").writeText("1")
        File(dir, ".configs_v31").writeText("1")
        File(dir, ".configs_v32").writeText("1")
        File(dir, ".configs_v33").writeText("1")
        File(dir, ".configs_v34").writeText("1")
        File(dir, ".configs_v35").writeText("1")
        File(dir, ".configs_v36").writeText("1")
        File(dir, ".configs_v37").writeText("1")
        File(dir, ".configs_v38").writeText("1")
        File(dir, ".configs_v39").writeText("1")
        File(dir, ".configs_v40").writeText("1")
        File(dir, ".configs_v41").writeText("1")
        File(dir, ".configs_v42").writeText("1")
        File(dir, ".configs_v43").writeText("1")
    }

    private fun parseColors(v: String): List<Pair<Int, Int>> = v.split(",").mapNotNull { part ->
        val bits = part.trim().removePrefix("#").split(":")
        val col = bits.getOrNull(0)?.trim()?.toIntOrNull(16) ?: return@mapNotNull null
        val tol = bits.getOrNull(1)?.trim()?.toIntOrNull() ?: 20
        col to tol
    }

    private fun f(k: String) = text(k).toFloat()
    private fun l(k: String) = text(k).toLong()

    val rodSlot get() = l("rodSlot").toInt()
    val stopOnPause get() = text("pauseMode") == "stop"
    val castX get() = f("castX")
    val castY get() = f("castY")
    val castHoldMs get() = l("castHoldMs")
    val startDelayMs get() = l("startDelayMs")
    val biteTimeoutMs get() = l("biteTimeoutS") * 1000
    val shakeTapPauseMs get() = l("shakeTapPauseMs")
    val shakeRingBrightness get() = l("shakeRingBrightness").toInt()
    val shakeInsideMax get() = l("shakeInsideMax").toInt()
    val shakeRingHits get() = l("shakeRingHits").toInt().coerceIn(1, 16)
    val reelY get() = f("reelY")
    val reelXStart get() = f("reelXStart")
    val reelXEnd get() = f("reelXEnd")
    val fishColors get() = parseColors(text("fishColors"))
    val fishCheckUp get() = f("fishCheckUp")
    val fishRim get() = l("fishRim").toInt()
    val dualTracks get() = text("dualTracks").split(",").mapNotNull { it.trim().toFloatOrNull() }
    val fishCheckDown get() = f("fishCheckDown")
    val barBrightness get() = l("barBrightness").toInt()
    val barByEdges get() = text("barMode") == "edges"
    /** Darkness mode (Duskwire): the bar is darker than the track; barBrightness is then the MAX R+G+B. */
    val barByDark get() = text("barMode") == "dark"
    /** Pale mode (Masterline's default skin): the bar's brightest channel >= barBrightness and its darkest >= 170. */
    val barByPale get() = text("barMode") == "pale"
    val barByWarm get() = text("barMode") == "warm"
    val barByLavender get() = text("barMode") == "lavender"
    val smartBar get() = text("barTracking") == "smart"
    val trackDarkShare get() = f("trackDark")
    val reelYAlt get() = f("reelYAlt")
    val recordReels get() = text("recordReels") == "on"
    val fishByContrast get() = text("fishMode") == "contrast"
    val fishByBlade get() = text("fishMode") == "blade"
    val fishContrast get() = l("fishContrast").toInt()
    val barEdgeColor get() = parseColors(text("barEdgeColor"))
    val barRedness get() = l("barRedness").toInt()
    val accelHold get() = f("accelHold")
    val accelRelease get() = f("accelRelease")
    val latency get() = f("latency")
    val velSmooth get() = f("velSmooth")
    val reelPulse get() = text("reelStyle") == "pulse"
    val pulseKp get() = f("pulseKp")
    val pulseKd get() = f("pulseKd")
    val pulseMinMs get() = l("pulseMinMs")
    val inputBonus get() = text("inputBonus") == "on"
    val parry get() = text("parry") == "on"
    val parryDelayMs get() = l("parryDelayMs")
    val recordCheck get() = text("recordCheck") == "on"
    val chargeRelease get() = text("chargeRelease") == "on"
    val chargeLeadMs get() = l("chargeLeadMs")
    val miguWatch get() = text("miguWatch") == "on"
    val miguLeadMs get() = l("miguLeadMs")
    val recordLeadMs get() = l("recordLeadMs")
    val inputBonusMs get() = l("inputBonusMs")
    val bias get() = f("bias")
    val holdX get() = f("holdX")
    val holdY get() = f("holdY")
    val lostMs get() = l("lostMs")
    val afterCatchMs get() = l("afterCatchMs")
    val noteChase get() = text("noteChase") == "on"
    val laserPark get() = text("laserPark") == "on"
    val zones get() = text("zones") == "on"
    val flipAtProgress get() = f("flipAtProgress")
    val noteColors get() = parseColors(text("noteColors"))
    val noteMemoryMs get() = l("noteMemoryMs")
    val noteChaseFrom get() = f("noteChaseFrom")
    val noteFarDistance get() = f("noteFarDistance")
    val noteTop get() = f("noteTop")
    val noteBottom get() = f("noteBottom")
    val minigame get() = text("minigame")
    val isRhythm get() = minigame == "rhythm"
    val zodiacSlotsX get() = text("zodiacSlotsX").split(",").mapNotNull { it.trim().toFloatOrNull() }
    val zodiacY get() = f("zodiacY")
    val zodiacManual get() = text("zodiacMode") != "auto"
    val zodiacAppear get() = l("zodiacAppear").toInt()
    val rhythmLanes get() = text("rhythmLanes").split(",").mapNotNull { it.trim().toFloatOrNull() }
    val rhythmY get() = f("rhythmY")
    val rhythmOffsetMs get() = l("rhythmOffsetMs")
    val clockX get() = f("clockX")
    val clockY get() = f("clockY")
    val clockRadius get() = f("clockRadius")
    val clockLeadMs get() = l("clockLeadMs")
    val lullabyMode get() = text("lullabyMode")

    /** Advanced → General: the few non-basic numbers worth touching; the rest sits in the folded Expert card. */
    val generalKeys = setOf("startDelayMs", "afterCatchMs", "lostMs", "shakeTapPauseMs", "castX", "castY", "holdX", "holdY", "barTracking")

    /** Advanced → This rod: special options, shown only when the config uses them (switch on / that minigame). */
    val rodExtras: Map<String, (Map<String, String>) -> Boolean> = run {
        fun on(k: String): (Map<String, String>) -> Boolean = { it[k] == "on" }
        fun game(g: String): (Map<String, String>) -> Boolean = { it["minigame"] == g }
        mapOf("laserPark" to on("laserPark"), "parry" to on("parry"), "parryDelayMs" to on("parry"),
            "recordCheck" to on("recordCheck"), "recordLeadMs" to on("recordCheck"), "zones" to on("zones"),
            "miguWatch" to on("miguWatch"), "miguLeadMs" to on("miguWatch"),
            "chargeRelease" to on("chargeRelease"), "chargeLeadMs" to on("chargeRelease"),
            "inputBonus" to on("inputBonus"), "inputBonusMs" to on("inputBonus"),
            "flipAtProgress" to { v: Map<String, String> -> (v["flipAtProgress"]?.toFloatOrNull() ?: 0f) != 0f },
            "rhythmOffsetMs" to game("rhythm"), "clockLeadMs" to game("clock")) +
            listOf("noteChase", "noteChaseFrom", "noteFarDistance", "noteMemoryMs", "noteColors", "noteTop", "noteBottom").associateWith { on("noteChase") }
    }

    /** Basic options that only matter for one minigame: shown on Basics only when that minigame is picked. */
    val onlyFor = mapOf("lullabyMode" to "clock", "zodiacMode" to "zodiac", "reelStyle" to "reel")
}

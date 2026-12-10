package dev.fischmacro

/**
 * Numbers for the status strip and the exported log, so a change can be judged at a glance (2026-12-10: the user
 * felt MiguRod run 3 was worse than run 2 and it took a log dig to confirm). A "catch" is a round with a real
 * minigame (≥ [Config.REAL_GAME_MS]): the macro can't tell a lost fish from a caught one. Per hour = per hour of
 * running time (pauses don't count). Starts over with each screen share session and when the config changes, since
 * rods aren't comparable.
 */
object SessionStats {
    private var config: String? = null
    private var catches = 0
    private var gameMs = 0L
    private var activeMs = 0L

    @Synchronized fun reset(cfg: String? = null) { config = cfg; catches = 0; gameMs = 0L; activeMs = 0L }

    /** One finished round: [roundMs] from the cast to the end (rod check included), [gameMs] the minigame, if any. */
    @Synchronized fun round(cfg: String?, roundMs: Long, gameMs: Long?) {
        if (cfg != config) reset(cfg)
        activeMs += roundMs
        if (gameMs != null && gameMs >= Config.REAL_GAME_MS) { catches++; this.gameMs += gameMs }
    }

    /** For the strip, e.g. "412/h · 7.9 s"; null before the first catch. */
    @Synchronized fun short(): String? =
        if (catches == 0 || activeMs <= 0) null
        else "%d/h · %.1f s".format(Math.round(catches * 3_600_000.0 / activeMs), gameMs / 1000.0 / catches)

    /** For the log, e.g. "MiguRod: 17 catches in 2.4 min, 425/h, avg reel 7.9 s". */
    @Synchronized fun line(): String =
        if (catches == 0) "${config ?: "-"}: no catches yet (${"%.1f".format(activeMs / 60_000.0)} min)"
        else "%s: %d catches in %.1f min, %d/h, avg reel %.1f s".format(config, catches, activeMs / 60_000.0,
            Math.round(catches * 3_600_000.0 / activeMs), gameMs / 1000.0 / catches)
}

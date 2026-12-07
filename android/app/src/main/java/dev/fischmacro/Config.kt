package dev.fischmacro

/**
 * Fixed detection constants. Everything you'd want to change is in Settings.kt
 * (editable in the app's Settings screen).
 */
object Config {
    const val SHAKE_PHASE_MAX_FACTOR = 3 // the shake phase never lasts longer than this x "Recast after"
    const val CLOCK_NO_HAND_MS = 4000L   // Lullaby: no dial hand seen this long = not the minigame
    const val CLOCK_MAX_MS = 60_000L     // Lullaby: a round never lasts longer than this
    // Two-bar minigame: where the two fingers hold (the game's hand icons sit at ~25% / 75%, 61% down).
    const val DUAL_HOLD_LX = 0.25f
    const val DUAL_HOLD_RX = 0.75f
    const val DUAL_HOLD_Y = 0.61f
    const val DUAL_RELEASE_WAIT_MS = 1500L   // at round end, wait at most this long for both fingers to lift
    const val QUICK_CAST_HOLD_MS = 300L  // quick cast: hold this long (a plain tap didn't cast)
    const val QUICK_CAST_WAIT_MS = 400L  // after the quick-cast hold, before checking the Power bar is gone (stuck touch)
    const val BONUS_MIN_MS = 25L         // Requiem fast taps: no press or release shorter than this
    const val HOTBAR_BACK_FRAMES_READING = 6 // hotbar back this many frames ends a reel even if something still reads as a bar
    const val REEL_MAX_MS = 90_000L      // no reel runs longer than this (safety net)
    const val HOTBAR_BACK = 8            // slot borders (of 9) that look like borders = hotbar showing = minigame over
    const val CAST_SETTLE_MS = 250L      // after the hotbar is back, before casting again
    const val AUTOPICK_MISSES = 2        // unmatched rod names in a row (same slot) before falling back to Default
    const val BLADE_TOP = 0.787f         // fishMode=blade (Oppressor): the band the dagger runs through (rows 850..952 of 1080)
    const val BLADE_BOTTOM = 0.881f
    const val BLADE_SHARE = 0.75f        // share of the band's rows in the dagger's colour
    const val FISH_NEAR = 0.03f          // several fish candidates: keep the one this close to the last fish (fraction of width)
    const val FISH_RIM_MAX_WIDTH = 0.008f // fishRim: a fish line is at most this wide (fraction of width)
    const val WORKER_STOP_MS = 1500L
    const val TOUCH_CHECK_MS = 350L
    const val REPAIR_MAX_FINGERS = 5     // stuck-touch repair escalates 2..this many fingers      // after the self-test tap, wait this long for the strip to see it     // on stop: wait this long for the macro thread to leave its frame
    const val SHAKE_RADIUS = 0.079f      // ring radius as a fraction of screen HEIGHT (~85px on 1080p)
    const val SHAKE_RADIUS_BAND = 6      // +/- px around the radius to look for the ring
    const val SHAKE_MAX_Y = 0.84f        // ignore rings centred lower than this (hotbar slots start at 0.845)
    const val SHAKE_MIN_Y = 0.10f        // ...and higher than this (Roblox's top bar: ≡ menu, chat, ⋯ - tapping those opens menus)
    const val CAST_BAR_MIN_H = 0.07f     // red Power bar column, fraction of the height (real 0.087-0.19, scenery <= 0.061)
    const val CAST_RETRY_WAIT_MS = 1000L
    const val REEL_LOST_NO_HOTBAR_MS = 6000L // bar lost but hotbar still hidden: the reel is still on, wait this long
    const val REAL_GAME_MS = 1500L       // a minigame this long was a real bite (ghost reels after a catch last < 0.2 s)  // before casting again when the first cast showed no Power bar
    const val POWER_BAR_Y = 0.772f       // the cast "Power" bar's fill row (visible only while holding to cast)
    const val SHAKE_SAME_SPOT_MS = 600L  // after a tap, ignore that spot this long (the button fades out)
    const val SHAKE_BAND_DARK = 13        // of 16 points just inside the ring that must be dark (real buttons: 15-16, text: <= 12)
    const val SHAKE_INSIDE_HITS = 4      // of 6 inside points must be dark
    // Fisch's own round buttons look like the SHAKE ring - ignore rings centred near these (x, y fractions).
    val SHAKE_IGNORE = listOf(0.876f to 0.866f /* jump */)  // + the rod button (Settings castX/castY)
    const val SHAKE_IGNORE_DIST = 0.05f  // fraction of screen width
    // SHAKE by its letters (ShakeTemplate): pure-white threshold, search rows, and match quality.
    const val SHAKE_WORD_WHITE = 235
    const val SHAKE_WORD_MIN_Y = 0.08f
    const val SHAKE_WORD_MAX_Y = 0.86f
    const val SHAKE_WORD_HIT = 0.80f     // share of letter pixels that must be pure white
    const val SHAKE_WORD_BAD = 0.05f     // share of between-letter pixels allowed to be white
    const val SHAKE_WORD_CANDIDATES = 400 // distinct spots checked against the stencil per frame (quick test rejects most)
    // Reel bar must be one solid run (gaps up to REEL_RUN_GAP of the width for the fish line/arrows),
    // >= REEL_BAR_FILL filled, with >= REEL_TRACK_DARK_SHARE of the rest of the track darker than
    // REEL_TRACK_DARK x the bar's brightness. Checked on 16 screenshots (tune/reel_check.py).
    const val REEL_RUN_GAP = 0.0066f     // 16 px on 2424
    const val REEL_RUN_GAP_PALE = 0.0165f // 40 px: Masterline's coloured <- -> arrows split its pale bar by ~33 px
    const val PALE_MIN = 170              // pale bar: darkest channel at least this (Masterline cream end 255,236,194)
    const val REEL_BAR_FILL = 0.85f
    const val REEL_TRACK_DARK = 0.6f
    // REEL_TRACK_DARK_SHARE is now the per-config setting "trackDark" (default 0.7).
    const val REEL_FULL_TRACK = 0.97f    // a "bar" this wide (of the track) is not a reel
    const val REEL_FROZEN_MS = 3000L     // fish and bar exactly still this long = not a live reel
    // SHAKE hidden under the bait text: ring-only search in the text area, after this long with none found.
    const val SHAKE_HIDDEN_AFTER_MS = 1000L
    const val SHAKE_HIDDEN_HITS = 24     // of 32 ring points (hidden SHAKEs scored 24-25, menu text 22)
    const val SHAKE_HIDDEN_Y0 = 0.63f
    const val SHAKE_HIDDEN_Y1 = 0.84f
    const val SHAKE_HIDDEN_X0 = 0.29f
    const val SHAKE_HIDDEN_X1 = 0.74f
    const val SHAKE_ROD_BTN_DIST = 0.012f // rod button: skip only rings centred within ~29 px of it
    const val ROD_CHECK_EVERY = 3        // read the rod name (OCR) every this many rounds, or when the selected slot changes

    // Stellarwave's reel bar: small pink arrows just outside both track ends prove it's on screen.
    const val TRACK_MARKER = 0xF5D1EF
    const val TRACK_MARKER_TOL = 35
    const val TRACK_MARKER_SEARCH = 0.012f   // look this far outside each track end (fraction of width)
    const val BAR_MIN_WIDTH = 0.03f      // at least this much bar (fraction of width), so text doesn't count
    // Rhythm minigame: ring edge sits this far left/right of the lane centre (fraction of HEIGHT,
    // ~80px on 1080p); all ring edges bright = the rhythm game is showing.
    const val RHYTHM_RING_EDGE = 0.074f
    const val RHYTHM_RING_MIN_BRIGHT = 400   // R+G+B of the coloured ring
    // Ring colour per lane, left to right: cyan, purple, yellow, pink.
    val RHYTHM_RING_COLORS = listOf(0x65FAFF, 0x8869FF, 0xFFF9AB, 0xF378C2)
    const val RHYTHM_RING_TOLERANCE = 40
    const val RHYTHM_TAP_MS = 30L
    const val RHYTHM_MERGE_NS = 15_000_000L  // lanes due within this of a tap are tapped with it (chords)
    const val RHYTHM_WAIT_NS = 25_000_000L   // a rhythm tap due within this: sleep until it instead of waiting for a frame
    // Hotbar (measured on 2424x1080): slot n's left edge = X0 + (n-1) * PITCH (fractions of width).
    const val HOTBAR_X0 = 0.2232f
    const val HOTBAR_PITCH = 0.06168f
    const val HOTBAR_SLOT_W = 0.0598f
    const val HOTBAR_BORDER_Y = 0.8454f      // the slot's top border
    const val HOTBAR_BORDER_INSET = 0.00825f // sample just right of the corner (stars sit mid-top)
    const val HOTBAR_TAP_Y = 0.912f
    const val EQUIP_WAIT_MS = 700L

    const val NOTE_FISH_EXCLUDE = 0.02f  // ignore note-coloured pixels this close to the fish line (its feather icon)
    // Zodiac minigame: row of 12 stars above the signs (white = done, purple = to do).
    const val ZODIAC_STAR_Y = 0.7639f
    const val ZODIAC_STAR_X0 = 0.3630f
    const val ZODIAC_STAR_PITCH = 0.024864f
    const val ZODIAC_STAR_UNLIT = 0x3C2461     // (60,36,97)
    const val ZODIAC_LOST_MS = 4000L           // puzzle counts as over only after this long unseen
    // Sign-appearance detection (measured on a recording, 2424x1080): edge energy per slot over this band.
    const val ZODIAC_BAND_TOP = 0.8407f
    const val ZODIAC_BAND_BOTTOM = 0.9370f
    const val ZODIAC_SLOT_HALF_W = 0.02475f    // +/-60px around each slot centre
    const val ZODIAC_SETTLE_MS = 150L          // wait for the panel fade-in before taking the baseline
    const val ZODIAC_PERSIST_MS = 200L         // a rise must last this long (the moving fish line doesn't)
    const val ZODIAC_RETRY_PAUSE_MS = 1000L    // all candidates failed: pause, then one more pass
    const val ZODIAC_STAR_WAIT_MS = 450L       // after a tap, wait this long for the star (a correct tap lights one in ~300ms)
    const val ZODIAC_TRIES_PER_SIGN = 12         // each remaining slot once per pass, never the same one twice

    const val REEL_DEBUG_LOG = true      // log every reel frame (tag FischReel) for tuning

    // Capture scale. Keep 1.0: the SHAKE ring is only ~2px thick and vanishes at half size.
    const val CAPTURE_SCALE = 1.0f
}

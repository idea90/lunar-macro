# agent.md — Lunar Macro (for AI agents working on this repo)

An Android app that plays the Roblox game **Fisch** on its own. It casts, taps SHAKE, plays the
reel minigame and the special rod minigames, then repeats.

Everything runs **on the phone**: Kotlin, no root, no PC needed at runtime.
The PC is only used to build, install and debug over `adb`.

- **Target device:** Google Pixel 9, **2424×1080 landscape**, Android 15 (API 35).
- **Package:** `dev.fischmacro`. The app's label is "Lunar Macro" (renamed from "Fisch Macro"; the package name stayed dev.fischmacro so configs and permissions are kept).
- **Source:** `android/app/src/main/java/dev/fischmacro/`, about 3000 lines of Kotlin. The UI is built entirely in code, with no XML layouts.

---

## 1. Rules for agents (read first)

1. **Install policy.** Small changes (UI tweaks, bug fixes): build, `adb install -r`, then verify.
   For big features (new minigame logic, controller rewrites) or anything that changes in-game behaviour,
   build first, then **ask the user for "go"** before installing.
   Installing kills the running macro, and it can lose a catch if the user is mid-fish.
2. **Touch and gesture code is fragile.** Gather evidence before changing it:
   - `adb logcat`;
   - `adb shell dumpsys input` (look at `TouchStatesByDisplay`);
   - screenshots.

   Never filter overlay touches by `deviceId`. Real finger taps also arrive as `deviceId -1`, because they pass through the accessibility input filter.
3. **The overlay must never look like game UI.** The macro reads its own screen.
   White or round overlay elements get mistaken for the SHAKE button, so keep the overlay dark.
4. **Low-RAM laptop (3.6 GB).** Never extract full-resolution video frames in bulk.
   Crop and downscale, and use `ffmpeg -threads 1`.
5. **Recording the phone for analysis:**
   `adb shell screenrecord --size 1212x540 --bit-rate 3000000 --time-limit 90 /sdcard/Download/x.mp4`.
   Run it in the background, then pull the file and delete it from the phone.
   Get the start time from the `adbd ... screenrecord` line in logcat to line the video up with the macro log.
6. The user's own screenshots are private. Only pull the specific ones they mention:
   `adb shell ls -t /sdcard/Pictures/Screenshots/`.
7. `third_party/Solar-Fishing` is a PC macro by Catman2608. It's **reference only**:
   no code or images are copied, and the README credits it.

---

## 2. Build, install, debug

```bash
cd android
./gradlew assembleDebug -q                       # APK: app/build/outputs/apk/debug/app-debug.apk (~16 MB, arm64 only)
adb install -r app/build/outputs/apk/debug/app-debug.apk
# after install the accessibility service rebinds in a few seconds:
adb shell dumpsys accessibility | grep -A3 "Bound services"
adb logcat -s FischMacro:* FischReel:*            # FischMacro = flow, FischReel = per-frame minigame detail
adb logcat -d | grep -c FATAL                     # crash check
adb exec-out screencap -p > shot.png              # full-res screenshot (2424x1080)
```

- **Dependencies:** Kotlin, Android SDK 35 (minSdk 26), and `com.google.mlkit:text-recognition:16.0.1` (on-device OCR).
- **Installing does not disable the accessibility permission.** If Android ever turns it off, the **user** has to turn it back on in Settings → Accessibility. Changing it via `adb settings put` gets blocked.

---

## 3. Architecture

| File | Role |
|---|---|
| `MacroService.kt` | Foreground service. Screen capture (MediaProjection → ImageReader, RGBA, full res), the **main loop**, all detection and every minigame. |
| `TapService.kt` | AccessibilityService. **Dispatches gestures** (tap / hold / multi-tap / continuous hold) and draws the **overlays**: the floating bar, the top status strip and the in-game settings panel. |
| `Settings.kt` | All tunable fields (`Field` list), **configs** (one Properties file per rod), presets and migrations, rod-name matching, app-wide toggles. |
| `SettingsForm.kt` | Settings UI shared by the in-game ⚙ panel and `SettingsActivity`. Tabs: Configs / Basics / Advanced. |
| `Ui.kt` | Theme (light/dark palettes) and widgets: cards, segmented control, switch, buttons. |
| `MainActivity.kt` | App home screen: overlay switch, auto-pick switch, status, how-to, ☀/☾ theme button. |
| `ProjectionActivity.kt` | Asks for screen-recording consent, then starts `MacroService`. |
| `Config.kt` | Fixed screen constants: positions as fractions of the landscape screen, thresholds. |
| `Screen.kt` | Landscape screen size helper. |

### Main loop (`MacroService.loop`)
```
Settings.load → if paused: pauseCapture() (surface=null, sleep) →
autoPickConfig() (OCR rod name; else ensureRodEquipped()) → cast() (+ stuck-touch check) →
shakeUntilReel() → REEL: reel() | RHYTHM: rhythm() | ZODIAC: zodiac() (→ reel() on timeout) | CLOCK: clock()
```
- `shakeUntilReel` looks **only** for the minigame named by the active config's `minigame` field. A wrong config means a hang until the bite timeout, which is why auto-pick exists.
- `withFrame { f -> ... }` gives the latest frame. `f.pixel(x,y)` returns `0xRRGGBB`.

### Gestures (`TapService`)
- **`hold`/`tap`/`tapMany`:** sent through `dispatchShort`, which **waits for the previous gesture to finish**. A cancelled multi-finger gesture can leave Android with stuck fingers.
- **`setHolding(true/false)`:** the reel's continuous hold. Holding is one 60-second stroke; releasing is a 1 ms tap that cancels it. Roblox ignored chained `willContinue` strokes, so this was the workaround.
- **Overlay taps:** only count if the overlay also saw the matching `ACTION_DOWN`, checked via `downTime`. Stray ACTION_UPs from the macro's own gestures used to toggle pause.
- **Stuck-touch symptom:** the cast "Power" bar stays on screen. `cast()` checks for this with `powerBarShowing`, tries one release tap, then stops with **"Touch stuck - restart phone"**. A phone restart clears it.

---

## 4. Detection details (all positions are fractions of 2424×1080 landscape)

### SHAKE (`findShake` = `findShakeWord` ?: `findShakeRing`)
- **By the word (first, added 2026-12-02):** the letters of "SHAKE" are pure white (≥235 on every channel) on any background, while the ring is only light grey (~180, ~136 on diagonals). `findShakeWord` counts pure-white pixels in 4×3 px cells (every 3rd row, every 2nd px). It then slides a word-sized box (enough white inside, ≤25% of that just around it), and checks the ≤8 best spots against `ShakeTemplate` (121×30 letter stencil, 1080p only) within ±5 px. It needs ≥80% of the letter pixels white and ≤5% of the between-letter pixels. Offline prototype: `tune/shake_word.py` (re-make the stencil with `make`). On 89 screenshots it found every SHAKE the ring test found, plus one the ring missed, with no false hits.
- **Hidden under the bait text (`findShakeHidden`, last resort, 2026-12-02):** SHAKE can be drawn under "Current Bait / Increases … / Touch To Open". After 1 s with no SHAKE found, it searches only the text area (x 0.29–0.74, y 0.63–0.84) for the thin grey ring. Each of 32 ring points must be light grey with the pixel 12 px further in ≥150 darker, and 24/32 must match. Offline, hidden SHAKEs scored 24–25 and menu text 22. It taps the inside spot (0.6 r) whose 13×13 patch has no text, not the centre. Logged as "hidden SHAKE ring". **Unverified:** whether that tap can open the bait menu. Prototype: `tune/ring_relaxed.py`.
- **Simulation test:** `ShakeSimTest` (android/app/src/test, see `tune/shake_sim/README.md`) runs the real `ShakeDetector` (plain Kotlin, `ShakeDetector.kt`) on modelled SHAKE buttons pasted over real screenshots. Run it after any SHAKE-detection change. It found and fixed a candidate-ranking bug that missed ~25% of positions on bright scenes. Now 2995/3024 are found by the word, 0 wrong taps.
- **By the ring (fallback, below):** used when no word matches, e.g. letters partly covered.
- The button is a white ring with a dark fill and the word SHAKE in the middle. Radius = `0.079 × height` (about 85 px).
- **Coarse pass every 8 px:** 4 of 6 inside points must be dark (`insideDark`), and 3 of the 4 cardinal ring points bright (`ringCross`).
- **Fine pass:** a 16-point ring test (`ringAt`, needs `shakeRingHits` = 12).
- **Then a dark band** at 0.8r: at least 13 of 16 points must be dark (`darkBand`). This rejects text like "Touch To Open" and bait info.
- **Where it searches:** only y between **0.13** (below Roblox's top bar, ≡/chat/⋯) and **0.84** (above the hotbar).
- **Skipped areas:** the floating bar (with a ring's margin), the status strip (exact bounds only: a margin there used to hide SHAKE near the top centre), the jump button, and rings centred within ~29 px of the rod/cast button (SHAKE often lands on top of it).
- **No double taps:** after a tap, that spot is ignored for **600 ms** while the button fades.

### Reel bar (`readReel`, `reel`)
- **Reading:** the row at `reelY` (0.819) between `reelXStart` and `reelXEnd`.
  - **Fish:** a "tall" line, meaning the pixel and the ones `fishCheckUp`/`fishCheckDown` above and below match `fishColors` (per config, default 0.014/0.037 h).
  - **Bar:** found by brightness, redness (Tryhard), or glowing edge colour (Pinion Aria).
  - **`fishMode=contrast`:** used by Stellarwave's fallback bar, where the fish is see-through. The fish is the spot that breaks the gradient, and the bar only counts when the pink track-end arrows are visible.
- **Bar must be one solid run (brightness mode, 2026-12-02):** the longest run of bar pixels (gaps ≤16 px for the fish line and arrows) must be ≥85% filled, and ≥70% of the rest of the track must be darker than 0.6× the bar's brightness. The bar centre and width come from that run. This stops "Touch To Open", hotbar names and scenery passing as a reel, which made the macro stop shaking. Checked offline with `tune/reel_check.py`: 10/10 real reels kept, 6/6 fakes rejected.
- **Not a reel:** a "bar" ≥97% of the track width (a still picture after catches) is rejected in `readReel`, and `reel()` stops if fish and bar stay exactly still for 3 s.
- **Control (`reelStyle`):**
  - `hold` (Hold & release): brake-early bang-bang, using bar velocity and stopping distance (`accelHold`, `accelRelease`, `latency`). It always limit-cycles: the bar swings around the fish.
  - `pulse` (Steady pulses, `PulseReel`, Default config only): predicts the bar `latency` ahead from the presses already sent, turns a PD target (`pulseKp`, `pulseKd`) into a duty cycle, and sends hold/release pulses no shorter than `pulseMinMs`. Far from the fish it falls back to the bang-bang chase. Each FischReel line gets `mode=hover|chase duty=…`.
  - **Measured physics (Pixel 9, 2026-12-02):** hold ≈ +0.47, release ≈ −0.56 screen widths/s², input delay ≈ 0.10 s. The old 1.5 release value was ~3× too high.
  - **Offline tuning:** `tune/reel_sim.py <log>` replays logged fish paths against the bar model; `tune/reel_analyze.py <log> [-v]` summarises a log. Capture logs with `adb logcat -v time -s FischReel:* FischMacro:*`.
- **Note chase (Pinion Aria):** the bar chases falling ♪ notes (`noteChase`).

### Rhythm (Tranquility rod, `RhythmTracker`, rewritten 2026-12-02)
- **Layout:** four lanes at `rhythmLanes` and `rhythmY`. The game is detected by each lane's coloured target ring (`rhythmShowing`).
- **Notes:** circles that fall at a steady ~0.64 screen heights/s. The game rates each hit **SICK!!** (teal), **Good!** (green) or **Bad** (orange).
- **Old rule** (tap while the ring centre is bright, 90 ms cooldown): tapped each note 2–3 times. The 1st tap (~100–200 ms early) was ignored, the 2nd was judged, and every Good/Bad followed a 3rd tap.
- **New rule:** on each lane's centre line above the ring, lane-coloured runs are note outlines (or the whole note in the yellow lane, whose fill matches). A note is a run's lower end with a run's upper end one diameter (2×0.0815 h) above it. Notes are followed by predicted position and tapped **once** at predicted arrival + `rhythmOffsetMs` (default −50). This still works after the note slides behind the ring and in dense, overlapping runs. New notes must first be seen ≥0.30 h above the ring, so hit flashes can't start one. Between frames it sleeps until a tap is due.
- **Faster songs:** one shared speed is learned from all lanes (accepted 0.2–5 h/s, up to ~8× normal), and the matching tolerance grows with speed × time since the note was last seen. `RhythmReplayTest.fasterSongs` replays the round time-compressed 2× and 3×: 36/36 notes tapped exactly once, no extras, median timing 0 ms. **Untested limit:** `dispatchShort` keeps ~90 ms between separate gestures (stuck-pointer safety), so notes in different lanes closer than that get delayed taps.
- **Offline check:** `tune/rhythm/` has a recorded round (`rhythm2.mp4`), lane strips (`lanes.bin`), rating events (`judge.tsv`) and `compare.py`. `RhythmReplayTest` replays the round through the real tracker. Result: one tap per judged note (39 vs 65 old taps), no doubles, and taps within ~13 ms of the old SICK-earning taps. Not yet verified live.

### Stellarwave Melody (zodiac puzzle, `zodiac`)
- **Layout:** 12 sign slots (`zodiacSlotsX`, y 0.875), plus a stars row at y 0.764 that counts progress. **Stars carry over between casts.**
- **How signs appear:** the remaining signs pop up **one at a time, in zodiac order**, about 0.25 s apart. The macro records the order from each slot's edge energy (it ignores the moving white fish line) and taps each slot once, in order.
- **Signs already showing:** the first sign is often visible before the macro notices the puzzle. Per-slot "empty" energy is learned from rounds where a sign later appeared in that slot. It's stored in `zodiac_empty.properties`, keyed by screen size.
- **Wrong taps:** if a tap doesn't light a star, it tries the next candidate. The star wait is 450 ms.
- **Timeout:** if the puzzle runs out of time, the game shows a reel bar, which is played with `fishMode=contrast`.

### Lullaby rod (`clock`)
- **Dial:** a black half-ring above the bar, centre (0.5017, 0.8139), radius 0.1435·h. A hand swings end to end every ~0.6 s, at ~300°/s near the top.
- **Learning the ring:** per 2° step, the macro learns which parts are usually black.
  - **Hand:** a bright patch on a normally-black spot.
  - **Targets:** the rarely-black runs.
  - **Mark hides the hand:** the position is extrapolated from the last fully visible one, using a least-squares speed over 100 ms.
- **When it taps:** when the predicted angle `clockLeadMs` (60) ms ahead crosses the target. A red moon flash means a miss.
- **`lullabyMode`:**
  - **Resistant:** the small top mark; the small end marks are skipped, since the hand turns around there.
  - **Quickening:** the big light zone; it aims 8° inside the zone edge.
  - **Strengthening** (seen 2026-12-02, `tune/lullaby/lull1.mp4`, played by hand): one light zone at the top (~72–105°, ~33° wide ≈ 110 ms at the top). Each hit raises progress speed (+19% → +49%). The macro targets any non-end run and aims at its centre. Not yet verified with the macro playing.
  - **Others:** any mark (not verified yet).

### Auto-pick config (`autoPickConfig`)
- **Reading:** before each cast, finds the selected hotbar slot (white top border) and OCRs it with ML Kit.
- **Matching:** each config's `rodNames` is matched against the text. Exact match ignores spaces; otherwise every word of the name must start a word on the slot ("Pinion Aria" matches "Pinion's Aria").
- **No match:** uses **Default**.
- **When:** the name is read on the first round, every 3 rounds after that, immediately when a different hotbar slot is selected, and when no slot is selected. Reading it every round cost ~0.4 s. Slot pixels can't detect a rod swap in the same slot, because the slots are see-through and the scenery changes them.
- **Switch:** app-wide, file `auto_config_off.txt`.

---

## 5. Configs and storage (`/sdcard/Android/data/dev.fischmacro/files/`)

- **`profiles/<Name>.properties`:** one complete config per rod, holding **every** setting. The active one *is* the live settings.
- **`active_profile.txt`:** the name of the active config.
- **Built-in presets** (in `Settings.PRESETS`):

  | Config | Plays | Notes |
  |---|---|---|
  | **Default** | normal bar | can't be deleted |
  | **Tryhard** | red bar | |
  | **Pinion Aria** | notes | |
  | **Rhythm rod** | Tranquility | |
  | **Stellarwave Melody** | zodiac | |
  | **Lullaby Rod** | clock | |
  | **Halibut Harpoon** | dark purple bar | `barMode=edges` with bar colour 5448A1 (the bar (84,72,161) is lighter than the track (40,38,116) only in its middle rows), `reelY` 0.828, black fish with `fishCheckUp/Down` 0.010/0.025 (short fish line). **Chases the blinking blue "!"** above the bar (where you must hold the bar to gain progress), using the note-chase settings: noteColors 344BDF:22, noteTop/Bottom 0.74/0.80, chaseFrom 0, memory 800 ms. From one screenshot, 2026-12-02 (migrations v7–v9). |

  "Reset config" restores a config's preset.
- **Migrations** use marker files `profiles/.configs_v2` … `.configs_v9` (v6: Default → steady pulses + measured physics; v7: Halibut Harpoon config; v8: Harpoon gets Default’s reel control; v9: Harpoon chases its "!"). Add a new `vN` block in `seedProfiles` when presets gain keys.
- **App-wide files:**
  - `show_advanced.txt`
  - `overlay_hidden.txt`
  - `theme.txt` (`system`/`light`/`dark`)
  - `auto_config_off.txt`
  - `strip_pos.txt` (status strip position)
  - `zodiac_empty.properties`
- **Never edit these files over adb** (`adb push`, `sed -i`, etc.). The file becomes owned by the shell user, and the app then crashes with EACCES when it saves the config (2026-12-02). Change settings in the app, or add a `seedProfiles` migration.
- **Kotlin gotcha:** in `SettingsForm.Builder`, properties used inside `init {}` must be declared **above** it, or the app crashes with an NPE.

---

## 6. UI

- **Floating bar** (top-left, vertical, dark):
  - ▶/❚❚: tap to start or pause, hold to stop.
  - A status dot: green = running, amber = paused, grey = stopped.
  - ⚙: tap for the settings panel, hold to hide the overlay.
  - Drag it to move it.
- **Status strip:** starts top right, under Roblox's ⋯ button and the FPS counter (right-aligned, y 0.16, max width 11%). **Draggable**; the position is saved in `strip_pos.txt` (x from the right edge, y). The drag only counts presses that went DOWN on it. If it's dragged over the play area it can block SHAKE taps there. Shows the active config (plus the Lullaby mode). Not touchable. It used to sit top-centre, but the macro reads its own screen and the strip covered a SHAKE button's letters (2026-12-02). SHAKE never appears that far right (furthest seen: centre 81%, edge ~85%).
- **Settings panel:** in-game, from ⚙. The macro pauses while it's open.
  - Header, segmented Configs/Basics/Advanced tabs, and a sticky footer showing unsaved changes, with Reset and Save.
  - **Basics:** config chips, plus basic options. Some options only show for one minigame (`Settings.onlyFor`).
- **Theme:** light and dark grey/white. It follows the system unless the ☀/☾ button forces it.

---

## 7. Known gaps / not verified

- The Lullaby modes **Fortuitous, Prismatic and Serenity** haven't been seen yet; they use the generic "any mark" rule. Strengthening has its own rule but hasn't been checked live. **Quickening** is only validated on screenshots.
- The real Stellarwave timeout reel bar has been calibrated from screenshots only, not seen live.
- The two-stage SHAKE search was validated by replaying it on `calib/*.png` (about 8× fewer pixel reads). The live timing on the phone still needs checking in the log (`shake at … (found in Xms)`).
- **Hide game text via Roblox camera mode: removed for good (2026-12-02).** Second attempt also failed live. Camera mode had to be re-toggled after every cast (Fisch re-shows its UI when the cast lands). Reading the ⋯ menu state was fragile across scenes, and in live runs SHAKE often went untapped for 20+ s while it was on. The user asked for it to be removed. Don't bring it back. The SHAKE-word detector (`findShakeWord`) is the fix for text near SHAKE.

## 8. Other files

- `tune/`: reel simulator (`reel_sim.py`), log analysis (`reel_analyze.py`), a Pillow-free PNG pixel reader (`png_px.py`), and logged reels.
- `fisch_macro.py` and `config.json`: the original PC/ADB prototype. Obsolete.
- `calib/`: calibration screenshots plus zodiac/rhythm captures. Useful for replaying detectors offline with numpy/Pillow.
- `README.md`: user-facing setup, with credits.

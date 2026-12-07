# CLAUDE.md — Lunar Macro (for AI agents working on this repo)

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
./gradlew assembleRelease -q                     # release APK (no gesture lab); signed with the DEBUG key for now
./gradlew testDebugUnitTest -q                   # JVM tests; screenshot-based ones skip without local tune/ data
adb install -r app/build/outputs/apk/debug/app-debug.apk
# after install the accessibility service rebinds in a few seconds:
adb shell dumpsys accessibility | grep -A3 "Bound services"
adb logcat -s FischMacro:* FischReel:*            # FischMacro = flow, FischReel = per-frame minigame detail
adb logcat -d | grep -c FATAL                     # crash check
adb exec-out screencap -p > shot.png              # full-res screenshot (2424x1080)
```

- **Low-RAM laptop (3.6 GB):** `android/gradle.properties` caps Gradle (1024 MB heap, in-process Kotlin, 1 worker, no daemon). Build one variant at a time; debug+release together with a 2 GB heap froze the PC. Run `./gradlew --stop` when done.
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
- **Hidden under the bait text (`findShakeHidden`, last resort, 2026-12-02):** SHAKE can be drawn under "Current Bait / Increases … / Touch To Open". After 1 s with no SHAKE found, it searches only the text area (x 0.29–0.74, y 0.63–0.84) for the thin grey ring. Each of 32 ring points must be light grey with the pixel 12 px further in ≥150 darker, and 24/32 must match. Offline, hidden SHAKEs scored 24–25 and menu text 22. It taps the inside spot (0.6 r) whose 13×13 patch has no text, not the centre. Logged as "hidden SHAKE ring". **Unverified:** whether that tap can open the bait menu. (Its Python prototype was removed.)
- **Simulation test:** `ShakeSimTest` (android/app/src/test, see `tune/shake_sim/README.md`) runs the real `ShakeDetector` (plain Kotlin, `ShakeDetector.kt`) on modelled SHAKE buttons pasted over real screenshots. Run it after any SHAKE-detection change. It found and fixed a candidate-ranking bug that missed ~25% of positions on bright scenes. Now 2995/3024 are found by the word, 0 wrong taps.
- **By the ring (fallback, below):** used when no word matches, e.g. letters partly covered.
- The button is a white ring with a dark fill and the word SHAKE in the middle. Radius = `0.079 × height` (about 85 px).
- **Coarse pass every 8 px:** 4 of 6 inside points must be dark (`insideDark`), and 3 of the 4 cardinal ring points bright (`ringCross`).
- **Fine pass:** a 16-point ring test (`ringAt`, needs `shakeRingHits` = 12).
- **Then a dark band** at 0.8r: at least 13 of 16 points must be dark (`darkBand`). This rejects text like "Touch To Open" and bait info.
- **Where it searches:** only y between **0.13** (below Roblox's top bar, ≡/chat/⋯) and **0.84** (above the hotbar).
- **Skipped areas:** the floating bar (with a ring's margin), the status strip (exact bounds only: a margin there used to hide SHAKE near the top centre), the jump button, and rings centred within ~29 px of the rod/cast button (SHAKE often lands on top of it).
- **No double taps:** after a tap, that spot is ignored for **600 ms** while the button fades.

### Reel bar (`ReelReader.read`, `reel`)
- **Reading:** the row at `reelY` (0.819) between `reelXStart` and `reelXEnd`.
  - **Fish:** a "tall" line, meaning the pixel and the ones `fishCheckUp`/`fishCheckDown` above and below match `fishColors` (per config, default 0.014/0.037 h).
  - **Bar:** found by brightness, redness (Tryhard), or glowing edge colour (Pinion Aria).
  - **`fishMode=contrast`:** used by Stellarwave's fallback bar, where the fish is see-through. The fish is the spot that breaks the gradient, and the bar only counts when the pink track-end arrows are visible.
- **Bar must be one solid run (brightness mode, 2026-12-02):** the longest run of bar pixels (gaps ≤16 px for the fish line and arrows) must be ≥85% filled, and ≥70% of the rest of the track must be darker than 0.6× the bar's brightness. The bar centre and width come from that run. This stops "Touch To Open", hotbar names and scenery passing as a reel, which made the macro stop shaking. Checked offline with `tune/reel_check.py`: 10/10 real reels kept, 6/6 fakes rejected.
- **`fishRim` (Blade Of Glorp, 2026-12-02):** dark scenery seen through Glorp's see-through track matches the fish's dark core. With `fishRim` > 0, fish candidates (runs of fish pixels) only count if narrow (≤ `FISH_RIM_MAX_WIDTH`) and with a pixel of brightness (r+g+b) ≥ `fishRim` within ~4 px outside both sides. Glorp uses 280; 0 = off. Screenshot-verified only.
- **Smart bar tracking (`barTracking=smart`, `BarTracker.kt`, 2026-12-02):** the **default since migration v15** (the user tried it live and liked it; v15 sets smart in every config once). Classic is still selectable per config. follows the bar through a round instead of reading fresh each frame. Per frame:
  1. The classic reading is accepted while its **position** is within 0.03 of the physics prediction (accelHold/accelRelease/latency from our presses). The speed is the slope over the last 4 accepted readings. The round's bar width (median of the last 9 classic widths) is only used for boxes and gaps. Width is not used to reject readings: the bar grows in at the start of a round, and rejecting on width threw away good readings. Replaying the rule on the logs (`override_rate` in `tune/bar_motion.py`): classic is overruled in 0–0.9% of frames.
  2. Otherwise a box of that width is slid ±0.035 around the prediction and scored: colour 0.45 (bar pixels inside, or glowing edges at the ends), shape 0.35 (brightness step at both ends on rows y, y+0.0056h, y+0.011h), motion 0.2. A box needs a step ≥25 at both ends and a score ≥0.4.
  3. Otherwise the prediction fills the gap for up to 150 ms (the last fish too), then it searches afresh: classic first, or a box (score ≥0.75) if the width is known.
  4. Press check in the background: the bar's speed change over 150 ms vs our hold 0.10 s earlier. It's logged as `proved=a/n`. With ≥10 checks under 40% it searches afresh. **It never ends a reel.**
  - **Measured on ~16k logged frames (`tune/bar_motion.py`):** 97% agreement. But proof takes 2+ s or never comes (pulses hover, bar at track ends), so it can't gate reels. Prediction error at 150 ms is ≤0.015 (p99). Classic on Default is already clean: <0.6% jumps. Glorp's width is off in 14% of frames, with both ends moving; the cause is unknown (needs a recording).
  - **No ghost reels (2026-12-03, Masterline video):** a box reading needs the fish line visible right now. Before this, after a catch the tracker kept the last fish and found "bar ends" in the scenery, so the macro reeled nothing for 3–16 s per catch (the video showed real reels of 4.1–4.5 s, while the log had 7.3–20 s). Now the reading drops out ≤150 ms after the fish goes, and the reel ends after `lostMs` like classic. Test: `noGhostReelAfterTheFishIsGone`.
  - **Colour-free following, tried and shelved (2026-12-03, `tune/template_follow.py`):** tested on the Harpoon video against the logged colour readings (98% classic, so treated as truth). (1) A template of the bar, seeded from the first classic reading: it never moved (median error 0.019, half of frames >0.02 off). The see-through bar mostly shows the static track pattern underneath, so staying put matches best; blanking the fish line didn't help. (2) Adding an empty-track model learned from columns the bar isn't on, with bar = the window differing most: it jumped off the bar at once (median 0.104). Not worth more time now, since colour + BarTracker works for all rods except Masterline Lucis.
  - The ◀ ▶ track markers were not used: their colour differs per rod, and Harpoon has none.
  - FischReel lines get `src=classic|box|pred|find|find-box conf= lock= proved=`. Stellarwave (contrast fish) always uses classic. `dual()` doesn't use it yet.
  - Tests: `BarTrackerTest`:
    - a simulated reel: follow, a 100 ms gap with no loop afterwards, a one-frame misread, a dim bar found by shape, the press proof, and an inverted bar that is flagged but never lost;
    - the 7 screenshots must equal classic;
    - **real logged motion** redrawn from FischReel logs (reel_pulse_live, live_word, glorp): overruled ≤1.5% of frames. Today 0.55% / 0% / 0.85%. With the old width rule Glorp hit 3%. `BarTrackerReplayTest` replays recordings.
  - **Recordings:** the `recordReels=on` setting works in debug builds only. `ReelRecorder` writes `reel_rec/reel_<ms>.bin` (reel rows + time + hold, ~15 MB per reel). Pull them to `tune/reel_rec/` with `adb pull /sdcard/Android/data/dev.fischmacro/files/reel_rec`.
- **fishRim is inactive for Glorp (found 2026-12-02):** edges mode returns before the rim filter, so Glorp's `fishRim=280` has never run live. Its dark-scenery fix is NOT in effect. Running it in edges mode was tried on `glorp1.mp4` (every 10th frame, 255 reel frames): the fish was better in 18 frames, but the reading was lost in 22 (real fish dropped). So it was left off. Re-check on full-res recordings (`recordReels`) before enabling it. `findFish` (BarTracker) skips it in edges mode too, same as classic.
- **Several fish candidates = pick one, don't average (`ReelReader.pickFish`, 2026-12-04):** fish pixels used to be averaged over the whole row. On Glorp, dark rock behind the see-through track (~0.346, ~22 px wide, ~40 px tall in full res) matches the fish-core colour and passed the tall check, so the "fish" read 0.42–0.53 while the real line sat still at 0.608 (`glorp_laser.log`: 4.7% of frames jumped > 0.03 vs 1.2% in the 12-02 run; the fish was in the bar only 76–78% vs 90%). Now pixels are grouped into spots (gaps ≤ 6 px); one spot = as before; several = the one within `FISH_NEAR` (0.03) of the last fish, else the tallest-and-thinnest (`lineHeight` − width; the real line sticks out above and below the bar, ~8 px wide). The last fish is kept per track (`resetFish()` at every reel and two-bar round). Tests: `ReelReaderTest.glorpRockIsNotTheFish` (synthetic; the old average read ~0.42), `glorpScreenshotLime`.
- **Blade Of Glorp laser (`LaserWatch.kt`, `laserPark`, 2026-12-04):** wiki (user's screenshot): every 2 s a 20% chance of a laser after warning pulses; fish 30% slower during the warning; the strike gives "−66% Control" for 0.3 s, which in Fisch is the **bar-size** stat: the video shows the bar **shrinking to ~⅓ around its centre** (input works as normal); fish kept in the (shrunk) bar through those 0.3 s = +10% progress; progress gain/loss is then 0.25%/frame, fading over 2.5 s. Measured on the hand-played `tune/glorp/glorp_hand.mp4` (+ `touches_hand.txt`): the warning is a lime "!" disc at the centre (0.5, 0.556), **4 flashes 0.30–0.31 s apart, each only ~60 ms**; the beam lands 0.33–0.37 s after the 4th (1.31–1.35 s after the 1st) and lasts ~0.2 s. The user stops tapping during the warning. `LaserWatch` checks the disc every frame (lime share ≥0.35; video 0.62–0.73 lit, ≤0.06 otherwise) and predicts the strike from the 1st flash (re-timed from the 4th). WARNING → `PulseReel` parks (kd ×3, hover band 0.5×width); STRIKE (−50 ms…+400 ms) → the tracker may coast 450 ms (the beam washes out the bar row) and its (shrunk) widths don't feed the locked width. (A first version also scaled the bar physics ×0.34 for "−66% control"; wrong, removed.) The beam is the likely cause of "Glorp width off in 14% of frames". Glorp macro log frame gaps: p99 38 ms, 0.3% > 55 ms, so flashes are rarely missed. Test: `LaserWatchTest` (video flash timeline at 60 and 30 fps). **Live run (`tune/glorp/glorp_laser.mp4` + `.log`, video = log − 19:41:13.438):** all 8 warnings caught on the 1st flash, no false ones; beams land 50–80 ms after the predicted strike (inside the window). Ground truth = Glorp's bar colour during the 0.3 s (lime = fish inside, brown = outside; the log's in-bar numbers and `tune/laser_sim.py` were both far too pessimistic): parking 4/7 kept, old macro (`glorp1.mp4`) 2/3, by hand 3/3. Too few strikes to prove parking helps. The fish moves 0.03–0.04 during the strike vs a shrunk half-width of ~0.021, so it's partly luck; misses happened with the bar centred to 0.017. Migration v20 turns it on for Blade Of Glorp.
- **Masterline Rod (2026-12-02, screenshots only):** two skins, one hotbar name, so one config. Default skin: near-white bar on a **light** track, white fish pill. Sanctuarium Lucis: yellow bar with black lines on pale gold beads that are brighter than the bar, slate fish. New per-config settings for it:
  - `trackDark`: the dark-track share, 0 = off (it was the fixed `REEL_TRACK_DARK_SHARE` 0.7);
  - `reelYAlt`: a second bar row, tried when the first finds no reel. `ReelReader.lastRowY` tells BarTracker which row read the bar.
  Default skin reads on row 899 (bar 690+ bright, found arrow to arrow: centre exact, width ~0.15 vs real 0.21). Lucis reads on its bar's gold bottom outline, row 931 (yellowness ≥80; the beads end above it). Rows 931–932 work, 933 is below the bar, and at row 899 Lucis gives no reading (no false hit). Fish check is 28 px up and 1 px down: the pills span 866–932, and the fishing line crossed the Lucis pill at rows 896–902. Tests: `ReelReaderTest.masterlineBothSkins`.
  - **Live video, Lucis (2026-12-03, `calib/video/masterline1.mp4` + `tune/masterline_rec.log`):** width is now right (0.197), but colour often finds no bar. The bar changes height during the reel (top/bottom 872–943 vs 870–929), so row 931 is sometimes inside the bar. The fishing line crosses it, and the black lines and hands break up the yellow. In reels 4–5 the box search steered alone for 2.7–3.9 s at a wrong width (0.119). Tried and rejected: border colour (the bead outlines are the same dark gold) and per-column yellow coverage (the bar interior is too broken up). It catches anyway (Masterline is very strong). Open problem.
- **Duskwire (2026-12-02, screenshots only):** a small black bar (grey→black gradient, only ~0.054 wide) on a see-through dark track (R+G+B ~103–110), and a white fish line with a music note. Uses the new `barMode=dark` ("Darkness"): a bar pixel has R+G+B ≤ `barBrightness` (85). Shared rule: `ReelReader.barPixel`, also used by BarTracker. The grey left end is skipped, so the centre reads 0.004 right; `bias` −0.004 corrects it. `trackDark` 0, fish check 15 px up and 27 px down (the line spans rows 867–934). Non-reel screens (idle with bait text, hotbar, other) give no reading. Tests: `ReelReaderTest.duskwire`.
- **Halibut Harpoon video (2026-12-03, `calib/video/harpoon1.mp4` + `tune/harpoon_rec.log`; video = log + 18.70 s):** 11 reels. The reading is clean (~98% classic), the fish is in the bar 74–100% (lower when chasing "!" notes), and the longest mid-reel dropout was 142 ms. Every reel ended exactly `lostMs` (1.45–1.6 s) after the reel closed, and Fisch is idle again 0.15 s after the close. So the Harpoon preset (and migration v18, only if still at the old defaults) uses `lostMs` 700 and `afterCatchMs` 1000, saving ~1.8 s per ~10 s round. **The shorter after-catch pause is unverified:** check in a recording that every cast lands. Other rods keep 1500: older Default and Glorp logs have real dropouts of 0.8–1.46 s.
- **No pause after a catch (2026-12-04):** the user found the 3–4 s gap between catches too slow. It was "Reel over after" (lostMs 1500, waiting for the fish to stay gone) + "Wait after catch" (2000). The hotbar is hidden during every minigame and returns the moment it ends (`glorp_laser.mp4`: back at the close; the macro cast ~4 s later). Now: no reading + hotbar back (`hotbarBack`: ≥ `HOTBAR_BACK` 8 of 9 slot borders; idle screenshots 8–9, minigames 0–7, Waraxe's white bars give 7) on 2 frames ends the reel at once; lostMs still covers gaps inside a reel (hotbar hidden). `afterCatch()` waits for the hotbar (2 frames) + `CAST_SETTLE_MS` 250, with "Wait after catch" only as the cap. **Unverified live:** that a cast 250 ms after the hotbar returns always lands. **Stall fix (2026-12-07):** the user saw the macro stand still after catches in a bright scene; the hotbar rule only ran when nothing read as a reel, so scenery passing as a "bar" after the catch kept `reel()` going forever (no time limit). Now the hotbar back for `HOTBAR_BACK_FRAMES_READING` (6) frames ends the reel even with a reading, and `REEL_MAX_MS` (90 s) caps every reel. (Log had rolled over; cause inferred, not seen.)
- **Screen flashes (`FlashWatch.kt`, 2026-12-05):** a frame whose average brightness (16×9 grid) is > 20 (of 255) off its recent level is a flash (Darkheart slashes: black −57, then bright +25, then a dim tail). From then until 450 ms after the last flash frame the reel reads **blind**: `BarTracker.blind` returns the physics prediction and the last fish without reading the frame (and keeps "following", so the first reading after is checked against the prediction); classic mode gets no reading. A change lasting > 1 s is a new scene, not a flash. Test: `BarTrackerTest.flashFramesAreIgnored`.
- **Not a reel:** a "bar" ≥97% of the track width (a still picture after catches) is rejected in `ReelReader.read`, and `reel()` stops if fish and bar stay exactly still for 3 s.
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

### Two bars (Bellona's Waraxe, `dual()`, 2026-12-02)
- **Layout:** two reel bars side by side; each is pushed right while **its half** of the screen is pressed. Recording plus touch log in `tune/waraxe/`: right bar responds only to right-half presses; left mostly to left (some correlation with right-half presses, probably from simultaneous presses).
- **Settings:** `dualTracks` (default 0.122,0.482 | 0.518,0.877), bar row 0.833, fish 434B5B with `fishCheckDown` 0.025. Each half is read with `ReelReader.read(f, xs, xe)` (same solid-bar rules).
- **Control:** one steady-pulse controller per bar, both fingers driven through `TwoFingerHold`, holding at (0.25, 0.61) and (0.75, 0.61) where the game's hand icons are. Physics are Default's, not measured for this rod. Touch self-check after every round. **Not yet verified live.**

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
  - **Fortuitous** (seen 2026-12-03, `calib/video/lullaby1.mp4` 32–46 s, played by hand; the mode is picked by the user, "Fortuitous Harmony: Buffs Luck and Fish Weight"): one big light zone from the right end up to the top (0–~95°, identical in 6 frames). It uses the big-zone rule like Quickening, aiming 8° inside the top edge as the hand comes in. **Verified with the macro playing** (`calib/video/lullaby2.mp4` + `tune/lullaby_rec2.log`; video = log − 21:57:04.5): it found the zone at 0–94°, made 21 taps (one per swing, hand ~110° → predicted 75–85°), no red miss flash in the whole video, 3 catches. The round ends ~1.2 s after the dial disappears (the 2.5 s no-dial rule; small, not changed).
  - **Prismatic** (seen 2026-12-03, `calib/video/lullaby3.mp4`, 4 rounds played by hand): the ring is all black except the **two end marks** (~0–15° and ~165–180°), the same in every round. The generic rule skips end marks, so it found no target. Rule: `atEnd` runs, aimed at their centres. Not yet verified with the macro playing.
  - **Serenity:** not seen (hard to get). The user's friend says it's "a faster Prismatic". So for Serenity and any unknown mode: the generic rule, but if that finds no target and the only marks are the end ones, it taps the end marks. Timing uses the measured hand speed, so a faster hand is fine.

### Auto-pick config (`autoPickConfig`)
- **Reading:** finds the selected hotbar slot (a **bright** top border: white for most rods, coloured for some, e.g. Castbound's pink 255,147,177; favourite 181,182,113 excluded) and OCRs it with ML Kit. Unselected borders are usually (30,30,30) but some rods colour them too (e.g. dark teal), so "not grey" does not mean selected. Getting this wrong makes `ensureRodEquipped` tap the slot every round, which unequips the rod.
- **Matching:** each config's `rodNames` is matched against the text. Exact match ignores spaces; otherwise every word of the name must start a word on the slot ("Pinion Aria" matches "Pinion's Aria").
- **OCR mistakes (2026-12-03):** the hotbar was once read as "Śtarforged Spirit Halibut LHarpoon", and the config switched to Default between catches. Names of 7+ letters now also match with up to 1 wrong, missing or extra letter per 7 (`Settings.approxContains`, Sellers' algorithm). Test: `RodMatchTest`, using real OCR lines plus hotbar items that must not match.
- **Garbled names (2026-12-04):** "Šcavenger Sea Prince Blade Of ao Slorp" dropped Glorp to Default for a wasted round (Default's colours can't see Glorp's bar), which the user saw as the config changing mid-game. Two fixes: (1) word by word, each name word of 4+ letters may be 1 letter off (`byFuzzyWords`; `RodMatchTest` has the garbles plus the user's other hotbar items that must not match); (2) sticky: no match in the same slot as the last match keeps the current config until `AUTOPICK_MISSES` (2) reads in a row fail (`matchedSlot`/`missReads` in `autoPickConfig`). A Haiku review confirmed auto-pick only runs between rounds; the other way to change config mid-run is the user picking one in Settings (SettingsActivity doesn't pause the macro).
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
  | **Tryhard** | red bar | Bright red bar; fish line dark red over it, dark grey above/below. `reelY` 0.837 (the bar's middle; 0.819 was its rounded top edge), `trackDark` 0 (the track (52,48,40) isn't dark next to this bar), fish check 24 px up / 28 px down (15 up hit the track's red outline at row 888; 40 down was past the pill). Before this (2026-12-04 live run) the macro **never saw a Tryhard reel**. Now pulse control with measured physics (was bang-bang, release 1.5). Test `ReelReaderTest.tryhard` (fish 0.500, bar 0.500, w 0.060). Migration v21, only values still at the old defaults. |
  | **Pinion Aria** | notes | Wiki (2026-12-04): bar moves faster (+100% movement speed); a **missed note** costs −10% progress, −10% progress speed, +50% fish speed (a catch: +3% / +5%); 7 in a row = Resonance (fish follows the bar). Measured on `tune/pinion/pinion_base.log` (macro, 5 reels): hold +0.80, release −0.77 /s² (same fit on the normal rod gives 0.44/0.47); 5 of ~24 notes missed (= the 5 red bar flashes in the video), e.g. a note that appeared inside the bar was ignored until 30% fallen, then the old physics (release 1.5) braked too late. Now pulse control on the measured physics and `noteChaseFrom` 0 (migration v22, only old values). Reading checked: `ReelReaderTest.pinion` (fish 0.500, bar 0.500, w 0.118). |
  | **Rhythm rod** | Tranquility | |
  | **Stellarwave Melody** | zodiac | |
  | **Lullaby Rod** | clock | |
  | **Blade Of Glorp** | bar changes colour | dim brown (65,54,30) with the fish outside, lime (185,235,118) with it inside: `barMode=edges` with both colours. Fish core (40,49,45)±7 over the track (the dark track end is (28,36,37), so keep it tight), olive (86,107,60) over the bar. `reelY` 0.833, `fishCheckUp/Down` 0.012. From two screenshots, 2026-12-02 (migration v13). |
  | **Castbound** | bright rainbow bar | `barBrightness` 450 (the track sums ~316, above the default 215), `reelY` 0.824, fish = the purple sword 551A9C:28. Fish pixels inside the bar now continue the bar's run (the sword is ~20 px wide). From one screenshot, 2026-12-02 (migration v12). |
  | **Astraeus Serenade** | dark purple bar | `barMode=edges` on the violet border 453370; fish = the gold outline 9D8A6C of the fish pill; `reelY` 0.821, just above the sparkle that crosses the fish (it ruins colour matching at 0.833). From one screenshot, 2026-12-02 (migration v11). |
  | **Fabulous Rod** | pink-white bar | Bright pink-white bar on a dark track, solid pink fish line E8C1D1:12 (232,193,209) over and around it, `reelY` 0.833 (bar rows ~878–926), `fishCheckDown` 0.025 (the line ends ~933; 40 px down missed it), normal pulse control. From one screenshot, 2026-12-04 (migration v23). Test `ReelReaderTest.fabulous`. Wiki: the bar is 30% of the track, every 3 "slashes" (25% chance per 0.4 s) it grows to 50% and shrinks back over 3 s, plus +200% forced progress speed, so the width keeps changing (fine: BarTracker never rejects on width). Live run `tune/fabulous/fab1.*`: 6 catches in 52 s, fish in bar 92–100% every reel, no misreads. |
  | **Requiem** *(Experimental tag in the gallery, `Settings.EXPERIMENTAL`)* | teal-green bar | Bright teal-green bar on a dark track (30,43,37), dark teal fish line 1C4E40:30 (doesn't match the track; scenery below the track does, but only the track row is read), `reelY` 0.837, `fishCheckDown` 0.025 (line ends ~932), normal pulse control. From one screenshot, 2026-12-04 (migration v24). Test `ReelReaderTest.requiem` (fish 0.500, bar 0.500). The width reads 0.177 vs a real 0.234: the dark ← → arrows split the bright run, so only the part between them counts (centre exact; same quirk as Masterline's default skin). Wiki: **every start and end of an input while the fish is on the bar = +5% progress** (bar 40% wide; a "Click Threshold" exists, value unknown). So `inputBonus` (on for Requiem, migration v25): while hovering with the fish within 0.45×width of the bar centre, `PulseReel` switches press/release every `inputBonusMs` (225 = the user's own rhythm in the hand-played `tune/requiem/req_hand.mp4` + `touches_hand.txt`: hold ~210 ms, release ~240 ms, a tap every ~0.45 s, ~4.5 s reels; 50 gave 1.0–2.4 s reels but the user found it too fast; migrations v26/v27) with the PD duty splitting each 2×50 ms period (min `BONUS_MIN_MS` 25), instead of slow pulses. **Unverified live:** how many inputs the game counts (Click Threshold). |
  | **Onirifalx** | light blue bar | Light blue bar (179,221,245) on a dark track, solid black fish line: reads exactly like Default (fish 0.500, bar 0.500, w 0.188 on the 2026-12-05 screenshot; Solar Fishing also treats it as a plain rod). Own config for its name and tile (migration v31). Test `ReelReaderTest.onirifalx`. |
  | **Darkheart** | small black bar | Near-black bar (12–22) with white ← → arrows on a see-through grey track (71,82,75): `barMode=dark`, `barBrightness` 85, `trackDark` 0, `reelY` 0.833. The fish line's core is as black as the bar (17,17,17), so it's told apart only above/below the bar: `fishColors` 111111:12, fish check 27 px up / 30 px down. Width reads 0.049 vs a real 0.081 (the arrows split the dark run; centre exact). Wiki: bar 20% of the track; while the fish is inside the bar, 50% chance per fish movement to "slash" (+7% progress, fish stunned 0.3 s); slashes build "Darkness", 100 = one Dark Heart stack (the **three hearts above the track**, max 3), and a snapped line uses a stack and resets progress to 20%. Nothing extra to do: keeping the fish in the bar is the whole game. Live run `tune/darkheart/dh1.*` (2026-12-05): 3 catches but slow (12–16 s), fish in bar only 70–80%, ~2/3 of frames in chase mode. **Cause: every slash flashes the whole screen** (a near-black frame, a bright one ~0.23 s later, then dim frames; ~0.5 s, every few seconds): the tracker lost its lock in the black frames, then accepted a fake bar ~4× too wide from the dim ones and steered the wrong way for ~0.45 s. Fixed for all rods by `FlashWatch` (see Reel bar). A fit of the bar physics on this log gave hold +0.72, release −1.12 /s², but flash frames are in that data: re-measure on a run with the flash fix before changing them. From one screenshot, 2026-12-05 (migration v32). Test `ReelReaderTest.darkheart`. |
  | **Bellona's Waraxe** | two bars | `minigame=dual` (see Two bars). Migration v10. |
  | **Halibut Harpoon** | dark purple bar | `barMode=edges` with bar colour 5448A1 (the bar (84,72,161) is lighter than the track (40,38,116) only in its middle rows), `reelY` 0.828, black fish with `fishCheckUp/Down` 0.010/0.025 (short fish line). **Chases the blinking blue "!"** above the bar (where you must hold the bar to gain progress), using the note-chase settings: noteColors 344BDF:22, noteTop/Bottom 0.74/0.80, chaseFrom 0, memory 800 ms. From one screenshot, 2026-12-02 (migrations v7–v9). |

  "Reset config" restores a config's preset.
- **Migrations** use marker files `profiles/.configs_v2` … `.configs_v13` (v32: Darkheart config; v31: Onirifalx config; v29/v30: Oppressor press spot; v28: Oppressor config; v24: Requiem config; v23: Fabulous Rod config; v22: Pinion physics + chase notes at once; v21: Tryhard bar row/fish check/pulse; v20: Blade Of Glorp laser parking; v13: Blade Of Glorp; v10: Bellona's Waraxe; v11: Astraeus Serenade; v12: Castbound; v6: Default → steady pulses + measured physics; v7: Halibut Harpoon config; v8: Harpoon gets Default’s reel control; v9: Harpoon chases its "!"). Add a new `vN` block in `seedProfiles` when presets gain keys.
- **App-wide files:**
  - `show_advanced.txt`
  - `overlay_hidden.txt`
  - `theme.txt` (`system`/`light`/`dark`)
  - `auto_config_off.txt`
  - `quick_cast.txt` (Quick cast switch on the main screen, 2026-12-04: `cast()` holds `QUICK_CAST_HOLD_MS` 300 + `QUICK_CAST_WAIT_MS` 400 instead of `castHoldMs` + 500 for a Perfect cast; a plain tap didn't cast at all, live; off by default)
  - `strip_pos.txt` (status strip position)
  - `zodiac_empty.properties`
- **Never edit these files over adb** (`adb push`, `sed -i`, etc.). The file becomes owned by the shell user, and the app then crashes with EACCES when it saves the config (2026-12-02). Change settings in the app, or add a `seedProfiles` migration.
- **Kotlin gotcha:** in `SettingsForm.Builder`, properties used inside `init {}` must be declared **above** it, or the app crashes with an NPE.

---

## 6. UI

- **"Night sky" redesign (2026-12-02):** matches the icon and banner (`art/`). Colours live in `Ui.applyTheme`: charcoal page gradient `PAGE_TOP`/`PAGE_BOTTOM`, see-through `CARD` with a hairline `STROKE`, moon-silver accent `MOON_LIGHT`→`MOON_DARK` (`accentFill`). Light mode is a pale silver sky. `NightViews.kt` holds `StarfieldView` (gradient plus seeded faint stars and sparkles) only (the glowing `MoonButton` hero was removed 2026-12-04: the user found it "AI slop").
  - Main screen (2026-12-04, plain on purpose): logo + name (no tagline), one "Floating bar" switch card (title, a dot + one status line such as "Ready · Default", a hint line only when there's something to do; the hint is the "allow screen share" action when the bar is on without a share), an options card with icon rows, and a fold-out how-to. Refreshed every 1 s. No status pills, no glow.
  - Icons: line icons drawn for the app in `res/drawable/ic_*.xml` (24 grid, 2 px round strokes; sun, moon, sparkles, sliders, tap, chevrons, close, eye-off, play, pause, gear), tinted in code (`Ui.icon`/`Ui.tinted`, `TapService.withIcon`). No text glyphs (☀ ⚙ › ▶) are left in the UI.
  - **Debug builds are blue** (`Ui.debugBuild`, from FLAG_DEBUGGABLE, matching the debug icon): a blue night page, navy cards, blue-silver moon, and a blue overlay panel (`TapService.nightPanel` checks the flag itself, because the service never loads the theme). Release keeps charcoal and silver.
  - **Config tiles (2026-12-04):** each config row in Settings → Configs shows a wide 3:1 tile (108×36 dp, rounded) of that rod's minigame: `res/drawable-nodpi/rod_<config name as a_b_c>.webp`, 360×120, cropped from the user's own screenshots (sources 360×120 PNG in `art/tiles/`, full screenshots in `calib/tiles/`, git-ignored). They're looked up by name with `getIdentifier`; configs without one (custom ones) show their first letter. Crops must **not** include the player nameplate (username) or the Roblox version text bottom-left: Waraxe is a letterboxed bar strip for that reason. These replaced the rod item pictures from the wiki (removed from the repo for copyright; still in git history).
  - Overlay bar and strip: `nightPanel()` gradient. **Same sizes and layout as before** (the SHAKE search skips the overlay area), and ▶ stays green/red.

- **Export log (main screen, 2026-12-07):** `LogBook.kt` keeps the last 2000 flow lines and 3000 reel frames (~50 s) in memory (`LogBook.d` replaces `Log.d` in `MacroService`; Android's buffer only holds ~30 s while reeling, which lost the evidence of a reported stall). The row saves `Downloads/LunarMacro-log-<time>.txt` (header: app version, phone, active config and switches; the config file; both rings; this app's `logcat -d --pid`) via MediaStore and opens the share sheet, for users to send in.
- **Floating bar** (top-left, vertical, dark):
  - ▶/❚❚: tap to start or pause, hold to stop.
  - **Screen share is allowed in the app, not over the game (2026-12-04):** Main screen → "Allow screen share" (or the Stopped pill) runs `ProjectionActivity` with `EXTRA_START_PAUSED`; `MacroService` then holds the recording paused with `armed = true` (status "Ready", capture detached). ▶ in game just unpauses. With no session, ▶ opens the app with a toast instead of the consent prompt. Hold ▶ (stop) or "Stop recording" on pause ends the session, so it must be allowed in the app again. `armed` also skips "Stop recording" until the first ▶.
  - No status dot (removed 2026-12-04); the app's pills show the state.
  - ⚙: tap for the settings panel, hold to hide the overlay.
  - ✕: hides the overlay and ends the screen share (stops the macro). The app's "Floating bar" switch does the reverse: on = show the bar + ask for screen share (macro waits paused), off = hide + stop.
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

- **Oppressor (built 2026-12-05 while the user slept; NOT installed or run live yet; Experimental tag).** Config `Oppressor` (migration v28): `fishMode=blade` (`ReelReader.bladeFish`: a column is fish if ≥ `BLADE_SHARE` 0.75 of rows `BLADE_TOP..BLADE_BOTTOM` (0.787–0.881) are the dagger's blue-grey: R+G+B 250–720, blue 5–75 over red, blue ≥ green, so the teal water and the frets (they stop at the neck) don't count), bar by brightness on row 0.833, pulse control with normal physics ×1.3 (0.61/0.73, not measured), `parry` on. `ParryWatch.kt`: TAP HERE = its thin bright top edge (rows 0.205–0.245, x 0.33–0.67); marker = the biggest cluster of near-white (R+G+B ≥ 690) columns on the track band (0.79–0.89); while the box is up the bar's target is the marker (park damping), the tracker coasts up to 600 ms (the bar goes dark around a projectile) and keeps its width; the tap = release, then one 100 ms tap at (0.5, 0.37), when the brackets have closed (≤ `CLOSE_W` 0.0325 of the width or stopped shrinking) + `parryDelayMs` (0), fallback 1.1 s after the box. **"Box + 1.4 s" was not reliable** (one projectile landed ~1.0 s after its box); bracket floors are 0.028–0.032 and impact follows 0.03–0.23 s later. Tests: `ParryWatchTest` (3 projectiles from the full-res clip, `tune/oppressor/frames/*.bin`, local only: box seen, marker x, tap 0.06–0.43 s before impact), `ReelReaderTest.oppressorFrames` (11 full-res frames: dagger 0.500 in all, bar within 0.03). **Live runs 2026-12-05 (`tune/oppressor/opp_macro1/2.*`):** every projectile was a MISS ~0.2 s after TAP HERE showed. Cause: the macro pressed at (0.5, 0.5), **inside the TAP HERE box**, so steering presses (and a "tap at once" rule, since removed) were early box taps; the user explained the ball falls first and the slow window (black and white, brackets closing) opens when it reaches the bar. Now Oppressor presses just below the box at (0.5, 0.62) (migrations v29/v30; (0.78, 0.88), the user's apparent spot, didn't move the bar at all), no blind taps (no timer, no "vanished" rule), markers < 0.02 wide ignored (a 0.004 one fired at every reel start), "box gone" by time (400 ms), the tap is sent even while the bar is unreadable. **To verify live:** that "PARRY!" follows the tap (adjust `parryDelayMs`), the steering onto the marker, the dark-bar coasting, the 1.3× physics, and the dragon scene (box/marker detection there wasn't checked).
- **Oppressor analysis (2026-12-04).** Data: `calib/tiles/Screenshot_20261204-2312*/2313*` (full res), wiki screenshot, hand-played `tune/oppressor/opp_hand.mp4` + `touches_hand.txt` (video ≈ touches + 7.6 s; touch panel is portrait: screen x = panelY/24240, screen y = 1 − panelX/10800).
  - Look: a guitar-neck track (black, light-grey frets brighter than the bar), a grey metal bar (row 0.833, brightness ~400 vs track 30–50; it turns bluish in the second-parry dragon scene), the fish = a silver dagger the same grey as the bar inside it; only a 2–8 px line separates it (rows 848–952). Backgrounds change a lot: a black-and-white flash during projectiles, and an orange/red **dragon scene with a health bar that comes with the bounce-back (second) parry** (user, 2026-12-04; in `opp_hand.mp4` from ~74 s: "PARRY!" ~76 s, next TAP HERE ~86 s).
  - Wiki: bar 40%, 1.3× bar speed; a projectile lands at a random spot at the start and every 8–15 s; **parry** = bar on the landing marker + press the "Special Action" while the marker glows (+25%, a bounce-back second parry +10%); a miss = control ×0.85, progress ×0.88, bar stunned 2 s; 3 perfect catches → +100% on the 4th.
  - Mobile: the Special Action is a **"TAP HERE" box** (x ≈ 0.30–0.70, y ≈ 0.22–0.52) shown while the spiked ball flies; the landing marker is white corner brackets + a ◇ on the track. The user parries with **single taps in the box between bar presses** (never at the same time), so one finger is enough: move the press point into the box for the parry.
  - Plan: phase 1 plain reeling (bar by brightness, dagger by shape + `pickFish` continuity, own physics), phase 2 parries (detect the box, steer to the marker like the note chase, tap at the glow). **Full-res clip done** (`tune/oppressor/opp_full.mp4` 2424×1080 + `touches_full.txt`, 2026-12-04): TAP HERE shows **1.35–1.45 s before impact** (10 boxes); the marker's white brackets close from ~170 px to ~68 px (snug on the ◇) over ~1.2 s, then the marker vanishes = impact; the ◇'s "!" flickers throughout; the bar darkens ~0.2–0.55 s before impact whether tapped or not (a game visual). The user's 4 measurable parries: impact − tap (touch clock) = 9.11/9.14/9.15/9.16 s, i.e. **a fixed lead (±25 ms)**. Clock alignment with root (user-approved `su -c` read of `/proc/timer_list` = CLOCK_MONOTONIC, the touch clock): first touch 23:34:48.255, screenrecord requested 23:34:38.787, so video ≈ touch + 9.47 s − the encoder's start-up delay (~0.3–0.8 s) → **lead ≈ 0–0.5 s before impact**: the user taps late, when the brackets have closed on the ◇ (the wiki's "while glowing"). (Box-tap matching had suggested 0.36–1.36 s, but its tightest limits came from two dragon-scene boxes where box detection was unreliable.) Plan: tap TAP HERE ~0.25 s before the predicted impact (box appearance + ~1.4 s, cross-checked by the bracket closing), as a setting tuned live from "PARRY!"/"MISS". The TAP HERE box doesn't react to a tap.

## 8. Other files

- `tune/`: reel simulator (`reel_sim.py`), log analysis (`reel_analyze.py`), the reel and SHAKE-word checkers (`reel_check.py`, `shake_word.py`, Pillow via `tune/.venv`), gesture lab notes (`lab/`), and local test data (`reel_cases/`, `shake_sim/`, `rhythm/`; images are git-ignored).
- Unit tests (`android/app/src/test`): `ShakeSimTest`, `RhythmReplayTest`, `SettingsMigrationTest` (upgrade from v5 configs keeps user values, adds new rods, markers stop re-runs) and `ReelReaderTest` (fish/bar on 7 real reels across 5 rods, 2 non-reels, each with its rod's config; values checked by eye on the screenshots).
- `calib/`: calibration screenshots plus zodiac/rhythm captures. Useful for replaying detectors offline with numpy/Pillow.
- `README.md`: user-facing setup, with credits.

## 9. Review fixes (ultrareview, 2026-12-02)
- `Settings.load` builds the new values aside and swaps them in, so the macro thread never reads defaults halfway through a reload (the overlay reloads settings on the main thread).
- The shake phase has a hard cap of 3× "Recast after" that SHAKE taps don't extend, so a SHAKE look-alike can't hold the macro forever.
- Lullaby `clock()` stops after 4 s without a visible hand or 60 s total, because a dark scene can pass for the dial's black ring.
- NUMBER settings accept negative values (rhythm "Tap timing" is −50 by default).
- The settings form saves and resets the config it is showing (`formConfig`), not whatever auto-pick made active meanwhile.
- Rhythm doesn't block while a gesture is in flight: due lanes are collected and sent together, plus any due within 15 ms (chords). Gesture dispatch itself is unchanged (stuck-pointer safety).
- `RhythmTracker` matches lanes beyond the 4 known colours by brightness.
- `zodiac_empty.properties` is also keyed by the slot positions, and recalibrating them discards the learned data.
- `onDestroy` stops and joins the macro thread (up to 1.5 s) before closing the screen capture, because frames are read straight from the capture buffer.
- `ShakeSimTest` skips when its local-only backgrounds are missing (fresh clone).

## 10. Stuck touches: cause and fix (gesture lab, 2026-12-02)
- **Cause, reproduced:** cancelling or replacing an accessibility gesture while **2+ of its fingers are down** leaves those pointers stuck system-wide (`dumpsys input` shows them under DeviceId -1). No CANCEL is delivered, and every later injected touch is swallowed. Cancelling a **one**-finger gesture is clean, which is why the reel's hold/release (P5) never broke.
- **Recovery without a restart:** a normal tap with **at least as many fingers as are stuck** clears it, and it isn't delivered to any app. A reinstall or Home doesn't clear it.
- **Two independent fingers:** `TwoFingerHold.kt`. A finger lifts via a continued stroke whose last segment ends; a finger is pressed with a fresh gesture, only while ≤1 finger is down; one gesture at a time; keep-alive every 2 s. Survived three 8 s random stress runs (P11).
- **Self-check and repair (in the macro):** an invisible 8×8 px touchable probe window sits in the top-left corner and is always present. `touchWorks()` taps it and checks it saw the finger. `repairStuckTouches()` escalates 2, 3, 4, 5-finger taps on the probe, checking after each. **Never jump to many fingers:** with 2 stuck, a 10-finger tap exceeded Android's limit, got cancelled and left 11 stuck (phone restart needed). A tap with fewer fingers than are stuck changes nothing. Lab-verified for 2 and 3 stuck. It runs when the cast power bar stays up, after a round where nothing happened, and after every two-bar round.
- Details and per-pattern results: `tune/lab/README.md`. Lab: `GestureLabActivity`, debug only.

## 11. Audit fixes (2026-12-02)
- The gesture lab (`GestureLab.kt`, `GestureLabActivity`) lives in `src/debug` only: the release APK has no exported test activity.
- `TwoFingerHold.releaseAndWait()`: `dual()` waits (up to `DUAL_RELEASE_WAIT_MS`, 1.5 s) until both fingers are really up before any other gesture, instead of a fixed 200 ms sleep. A gesture sent while 2 fingers are still down is the stuck-touch cause (§10). Its old `check()` was removed: a throw there would crash the service.
- After an empty round (`Game.NONE`) the rod check runs on the next round.
- The overlay button no longer reloads settings from disk on every refresh.
- `dualTracks` must be exactly 4 numbers.
- Reel reading moved from `MacroService` to `ReelReader.kt` (plain Kotlin on `Pixels`) so it can be tested; `Settings.baseDirOverride` lets tests use a temp folder.
- Removed: the PC/ADB Python prototype (`fisch_macro.py`, `config.json`), `tune/shake_replay.py`, `tune/ring_relaxed.py`, `tune/png_px.py`, dead zodiac constants.
- **App icons and art (2026-12-02):** sources from the user are in `art/`: `icon.png`, `icon_debug.png` (blue, bug badge), `icon_experimental.png` (purple, flask, not used yet) and `banner.png` (README top). `tune/make_icon.py <png> <res dir> [scale]` turns one into an adaptive icon:
  - foreground: `mipmap-*/ic_launcher_foreground.png`, the artwork at 74% of the 108dp layer (62% for badged icons, so the badge isn't cut by the Pixel's circle mask);
  - background: a gradient made from the artwork's colours, `drawable/ic_launcher_background.xml`.
  The main icon is in `src/main/res`; the debug build overrides it with `src/debug/res`. The notification still uses the system compass icon.

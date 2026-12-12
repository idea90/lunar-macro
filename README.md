# Lunar Macro

![Lunar Macro](art/banner.png)

An Android app that plays the fishing loop in the Roblox game Fisch on the phone itself, with no PC
needed: **cast → tap SHAKE → play the reel minigame → repeat**. It sees the screen through Android's
screen recording and taps through an accessibility service.

Built and tuned on a Pixel 9 (2424×1080, landscape). Other screen sizes may need configs retuned.

## Supported rods

Built-in configs: Default, Tryhard, Pinion Aria, Rhythm rod, Lullaby Rod, Stellarwave Melody,
Halibut Harpoon, Bellona's Waraxe (two bars), Astraeus Serenade, Castbound, Blade Of Glorp.
With "Auto-pick config from rod" on, the app picks the config from the equipped rod.

## Install

Build the APK (needs the Android SDK; see `android/`):

```bash
cd android
./gradlew assembleRelease      # APK: app/build/outputs/apk/release/app-release.apk
```

Copy the APK to the phone and open it, or install over USB with `adb install -r <apk>`.

## Use

1. Turn on the tap permission: Settings → Accessibility → **Lunar Macro**.
2. Pick your rod in the app's Settings → Rods (or turn on auto-pick).
3. Turn on the overlay, open Fisch, tap **▶** and choose **"Entire screen"** when asked to record.
4. Tap ▶ again to pause, hold ▶ to stop. ⚙ opens settings, hold ⚙ to hide the bar. Drag the bar to move it.

If taps stop working ("Touch stuck"), the app tries to repair it itself; if that fails, restart the phone.

## For developers

`CLAUDE.md` explains how everything works: detection, timings, configs, and what was measured.
Unit tests: `./gradlew testDebugUnitTest` (some need local screenshots in `tune/` and are skipped without them).

## Credits

The Stellarwave Melody (zodiac) approach — tap the sign that changes, ignoring the moving fish line —
was inspired by reading Solar-Fishing by Catman2608 (https://github.com/Catman2608/Solar-Fishing).
No code or images from that project are included here.

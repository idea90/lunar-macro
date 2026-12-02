# Fisch mobile macro (Android + ADB)

Runs on your PC and controls your Android phone over USB: **cast → tap SHAKE → play the reel bar → repeat**.

## Setup
1. On the phone: Settings → About phone → tap *Build number* 7× → Developer options → enable **USB debugging**.
2. On the PC:
   ```bash
   sudo pacman -S android-tools     # or: sudo apt install adb
   pip install numpy pillow
   adb devices                      # accept the prompt on your phone
   ```
3. Open Fisch in landscape, equip your rod.

## Calibrate (required – values differ per phone)
```bash
python3 fisch_macro.py screenshot      # saves screen.png
python3 fisch_macro.py pick 1200 950   # shows the colour at that pixel
```
Take screenshots at each stage and fill `config.json`:

| key | what to set |
|---|---|
| `cast.x/y` | a spot on the screen that casts when held (not on a button) |
| `cast.hold_ms` | how long to hold for the power you want |
| `shake.color` | colour of the SHAKE button |
| `reel.y` | a pixel row going through the middle of the reel bar |
| `reel.x_start/x_end` | left/right ends of the reel bar |
| `reel.fish_color` | colour of the fish icon on that row |
| `reel.bar_color` | colour of your (white) catch bar on that row |

Open `screen.png` in any image viewer that shows cursor coordinates (e.g. GIMP) to find X/Y.

## Run
```bash
python3 fisch_macro.py run     # Ctrl+C to stop
```

Tips: if the bar overshoots, lower `reel.hold_ms`; if it can't keep up, raise it. If shake taps the wrong things, tighten `shake.tolerance` or raise `min_pixels`.

---

# Kotlin Android app (runs on the phone itself, no PC needed)

Project: `android/`. Build and install:
```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk   # or copy the APK to your phone
```
On the phone, open **Fisch Macro**:
1. Press **Enable tap permission** and turn on *Fisch Macro* under Accessibility.
2. Press **Start macro**, allow screen recording of the **entire screen**, then open Fisch with your rod equipped.
3. Stop it from the notification.

Tune positions/colours in `android/app/src/main/java/dev/fischmacro/Config.kt`, then rebuild.
Positions there are **fractions** of the landscape screen (e.g. pixel 1200 on a 2400-wide screen = 0.5).
Use the `screenshot` / `pick` commands above, or any colour-picker app on a phone screenshot, to find the values.

## Credits
The Stellarwave Melody (zodiac) approach — tap the sign that changes, ignoring the moving fish line —
was inspired by reading Solar-Fishing by Catman2608 (https://github.com/Catman2608/Solar-Fishing).
No code or images from that project are included here.

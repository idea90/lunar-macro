#!/usr/bin/env python3
"""
Simple Fisch (Roblox) auto-fishing macro for an ANDROID phone, driven from this PC over ADB.

Loop:  cast  ->  tap the SHAKE button until the reel bar appears  ->  play the reel minigame  ->  repeat

Commands:
  python3 fisch_macro.py screenshot          save screen.png from the phone (for calibration)
  python3 fisch_macro.py pick X Y            print the RGB colour at X,Y in screen.png
  python3 fisch_macro.py run                 start the macro (Ctrl+C to stop)

All coordinates/colours live in config.json -- calibrate them for your phone first (see README.md).
"""
import json
import subprocess
import sys
import time
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
CONFIG = json.loads((HERE / "config.json").read_text())


# ---------------------------------------------------------------- ADB helpers
class Phone:
    def __init__(self):
        # One persistent shell so taps don't pay adb's connection cost each time.
        self.shell = subprocess.Popen(
            ["adb", "shell"], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL, text=True,
        )

    def send(self, cmd):
        self.shell.stdin.write(cmd + " &\n")  # background so it never blocks the loop
        self.shell.stdin.flush()

    def tap(self, x, y):
        self.send(f"input tap {int(x)} {int(y)}")

    def hold(self, x, y, ms):
        # a swipe that doesn't move == press and hold for `ms` milliseconds
        self.send(f"input swipe {int(x)} {int(y)} {int(x)} {int(y)} {int(ms)}")

    @staticmethod
    def screen():
        """Grab the screen as an (H, W, 3) uint8 array using raw screencap (faster than PNG)."""
        data = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True, check=True).stdout
        w, h = int.from_bytes(data[0:4], "little"), int.from_bytes(data[4:8], "little")
        header = len(data) - w * h * 4  # 12 bytes on older Android, 16 on Android 12+
        px = np.frombuffer(data, dtype=np.uint8, offset=header).reshape(h, w, 4)
        return px[:, :, :3]

    def close(self):
        try:
            self.shell.stdin.close()
        finally:
            self.shell.terminate()


def color_mask(pixels, rgb, tol):
    diff = np.abs(pixels.astype(np.int16) - np.array(rgb, dtype=np.int16))
    return np.all(diff <= tol, axis=-1)


# ---------------------------------------------------------------- game logic
def find_shake(img):
    """Return the centre of the SHAKE button, or None."""
    c = CONFIG["shake"]
    step = 4  # sample every 4th pixel for speed
    small = img[::step, ::step]
    ys, xs = np.nonzero(color_mask(small, c["color"], c["tolerance"]))
    if len(xs) < c["min_pixels"]:
        return None
    return int(np.median(xs)) * step, int(np.median(ys)) * step


def read_reel(img):
    """Return (fish_x, bar_center_x) on the reel row; either may be None."""
    r = CONFIG["reel"]
    row = img[r["y"], r["x_start"]:r["x_end"]]
    fish = np.nonzero(color_mask(row, r["fish_color"], r["tolerance"]))[0]
    bar = np.nonzero(color_mask(row, r["bar_color"], r["tolerance"]))[0]
    fish_x = r["x_start"] + fish.mean() if len(fish) else None
    bar_x = r["x_start"] + bar.mean() if len(bar) else None
    return fish_x, bar_x


def cast(phone):
    c = CONFIG["cast"]
    print("[cast]")
    phone.hold(c["x"], c["y"], c["hold_ms"])
    time.sleep(c["hold_ms"] / 1000 + 0.5)


def shake_until_reel(phone):
    """Tap the shake button until the reel minigame shows up. Returns True if reel started."""
    deadline = time.time() + CONFIG["shake"]["timeout_s"]
    while time.time() < deadline:
        img = phone.screen()
        fish_x, bar_x = read_reel(img)
        if fish_x is not None and bar_x is not None:
            return True
        pos = find_shake(img)
        if pos:
            print(f"[shake] tap {pos}")
            phone.tap(*pos)
    print("[shake] timed out, recasting")
    return False


def reel(phone):
    r = CONFIG["reel"]
    print("[reel]")
    misses = 0
    while misses < r["lost_frames"]:
        fish_x, bar_x = read_reel(phone.screen())
        if fish_x is None or bar_x is None:
            misses += 1
            continue
        misses = 0
        # holding moves the bar right, releasing lets it drift left
        if fish_x > bar_x + r["deadzone_px"]:
            phone.hold(r["hold_x"], r["hold_y"], r["hold_ms"])
    print("[reel] done")
    time.sleep(CONFIG["after_catch_s"])


def run():
    phone = Phone()
    print("Fisch macro running - Ctrl+C to stop")
    try:
        while True:
            cast(phone)
            if shake_until_reel(phone):
                reel(phone)
    except KeyboardInterrupt:
        print("\nstopped")
    finally:
        phone.close()


# ---------------------------------------------------------------- calibration
def screenshot():
    from PIL import Image
    Image.fromarray(Phone.screen()).save(HERE / "screen.png")
    print(f"saved {HERE / 'screen.png'}")


def pick(x, y):
    from PIL import Image
    img = np.array(Image.open(HERE / "screen.png").convert("RGB"))
    print(f"({x}, {y}) -> RGB {list(img[y, x])}   (image is {img.shape[1]}x{img.shape[0]})")


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "run"
    if cmd == "screenshot":
        screenshot()
    elif cmd == "pick":
        pick(int(sys.argv[2]), int(sys.argv[3]))
    elif cmd == "run":
        run()
    else:
        print(__doc__)

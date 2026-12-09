"""Noiseform zone test data: crops of the warning box and the track band from a 1212x540 hand video.

    tune/.venv/bin/python tune/zone_grid.py video.mp4 out.bin t0 [t0 ...]

For each event (t0 = first warning flash, seconds) writes frames from t0-1.0 to t0+3.6 at 10 fps.
Format (big-endian): b"ZONE", int32 events; per event: float32 t0, int32 frames; per frame: int32 t_ms (video time),
warning box 100x100 RGB (x 556..655, y 258..357) then track band 500x40 RGB (x 360..859, y 430..469).
Read by ZoneWatchTest (coordinates x2 = full res 2424x1080).
"""
import struct, subprocess, sys

WX, WY, WS = 556, 258, 100
BX, BY, BW, BH = 360, 430, 500, 40
FPS = 10


def grab(video, t, dur, crop, w, h):
    out = subprocess.run(["ffmpeg", "-loglevel", "error", "-threads", "1", "-ss", str(t), "-t", str(dur), "-i", video,
                          "-vf", f"fps={FPS},crop={crop}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
                         check=True, capture_output=True).stdout
    n = len(out) // (w * h * 3)
    return [out[i * w * h * 3:(i + 1) * w * h * 3] for i in range(n)]


def main():
    video, dst, t0s = sys.argv[1], sys.argv[2], [float(x) for x in sys.argv[3:]]
    with open(dst, "wb") as f:
        f.write(b"ZONE" + struct.pack(">i", len(t0s)))
        for t0 in t0s:
            start, dur = max(0.0, t0 - 1.0), 4.6
            warn = grab(video, start, dur, f"{WS}:{WS}:{WX}:{WY}", WS, WS)
            band = grab(video, start, dur, f"{BW}:{BH}:{BX}:{BY}", BW, BH)
            n = min(len(warn), len(band))
            f.write(struct.pack(">fi", t0, n))
            for i in range(n):
                f.write(struct.pack(">i", int(round((start + i / FPS) * 1000))) + warn[i] + band[i])
            print(f"t0 {t0}: {n} frames")


if __name__ == "__main__":
    main()

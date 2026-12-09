"""Noiseform zone-time bar test data from a FULL-RES (2424x1080) video: the track rows during each zone window.

    tune/.venv/bin/python tune/zone_ends.py video.mp4 out.bin strike:tri [strike:tri ...]

strike = beam time in the video (s), tri = the ▲ zone centre from the macro log (fraction of width).
Writes 10 fps frames from strike-2.3 s to strike. Format (big-endian): b"ENDS", int32 events; per event: float32 strike,
float32 tri, int32 frames; per frame: rows 880..925 (46) x columns 712..1711 (1000) RGB. Read by ZoneWatchTest.
"""
import struct, subprocess, sys

X0, Y0, W, H = 712, 880, 1000, 46


def main():
    video, dst = sys.argv[1], sys.argv[2]
    evs = [tuple(float(v) for v in a.split(":")) for a in sys.argv[3:]]
    with open(dst, "wb") as f:
        f.write(b"ENDS" + struct.pack(">i", len(evs)))
        for strike, tri in evs:
            out = subprocess.run(["ffmpeg", "-loglevel", "error", "-threads", "1", "-ss", str(strike - 2.3), "-t", "2.35",
                                  "-i", video, "-vf", f"fps=10,crop={W}:{H}:{X0}:{Y0}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
                                 check=True, capture_output=True).stdout
            n = len(out) // (W * H * 3)
            f.write(struct.pack(">ffi", strike, tri, n) + out[:n * W * H * 3])
            print(f"strike {strike}: {n} frames")


if __name__ == "__main__":
    main()

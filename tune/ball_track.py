"""Oppressor: follow the falling spiked ball by background subtraction (the camera is still during a reel).
Usage: ball_track.py video.mp4 pts.txt t_impact [t_impact ...]   (impact = the PARRY flash / MISS time)
Prints per frame: time to impact, ball bottom y, ball centre x (screen fractions)."""
import subprocess, sys, numpy as np
vid, ptsf = sys.argv[1], sys.argv[2]; imps = [float(a) for a in sys.argv[3:]]
t = np.array([float(x) for x in open(ptsf).read().split()])
W, H = 1212, 540; SC = 4                       # work at 1/4 of the video (303 x 135)
x0, x1, y0, y1 = int(.28 * W), int(.74 * W), int(.06 * H), int(.84 * H)
cw, ch = (x1 - x0) // SC, (y1 - y0) // SC
p = subprocess.Popen(["ffmpeg", "-v", "error", "-threads", "1", "-i", vid, "-fps_mode", "passthrough", "-vf",
    f"crop={x1-x0}:{y1-y0}:{x0}:{y0},scale={cw}:{ch}", "-f", "rawvideo", "-pix_fmt", "gray", "-"],
    stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
frames = []
while True:
    b = p.stdout.read(cw * ch)
    if len(b) < cw * ch: break
    frames.append(np.frombuffer(b, np.uint8).copy())
F = np.array(frames).reshape(-1, ch, cw).astype(np.int16); t = t[:len(F)]
for imp in imps:
    import os; post = float(os.environ.get("POST", "0.05")); idx = np.where((t >= imp - 1.8) & (t <= imp + post))[0]
    bg = np.median(F[idx], axis=0)
    print(f"== impact {imp}")
    ev = []
    for i in idx:
        m = (bg - F[i] > 45) & (F[i] < 70)
        rows = np.where(m.sum(1) >= 3)[0]
        if len(rows) == 0: continue
        # the biggest vertical group of such rows
        groups = np.split(rows, np.where(np.diff(rows) > 2)[0] + 1)
        g = max(groups, key=len)
        cols = np.where(m[g].sum(0) >= 2)[0]
        yb = (g[-1] * SC + y0) / H; yt = (g[0] * SC + y0) / H
        xc = ((cols.mean() if len(cols) else 0) * SC + x0) / W
        ev.append((t[i] - imp, yb, xc, len(g)))
    # falling: bottom passes each level for the first time after it was above 0.45 within 0.5 s
    for lvl in (0.5, 0.6, 0.7, 0.76):
        hit = [e for e in ev if e[1] >= lvl and e[3] >= 12 and any(lvl - 0.25 < f[1] < lvl - 0.05 and 0 < e[0] - f[0] < 0.4 for f in ev)]
        print(f"   bottom >= {lvl}: " + (f"{hit[0][0]:+.2f}s x {hit[0][2]:.3f}" if hit else "never"))

"""Prototype: follow the reel bar without colour rules (2026-12-03).
 1. Empty-track model: per column, the median of the band over the last ~1 s (the bar moves, the track doesn't).
 2. Bar template: found once where the band differs most from the empty track (a run of the expected width),
    then followed by best match (sum of abs differences) within +-SEARCH px of the last position, refreshed slowly.
Streams the video band through ffmpeg (low memory). Writes t, bar centre, width, match score per frame.
tune/.venv/bin/python tune/template_track.py video.mp4 rowTop rowBottom out.tsv [x0 x1] [fps]"""
import sys, subprocess, numpy as np
vid, y0, y1, out = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]
X0, X1 = (int(sys.argv[5]), int(sys.argv[6])) if len(sys.argv) > 6 else (783, 1641)
FPS = float(sys.argv[7]) if len(sys.argv) > 7 else 30.0
S = 2                                   # work at half resolution
w, h = (X1 - X0) // S, (y1 - y0) // S
cmd = ['ffmpeg', '-v', 'error', '-i', vid, '-vf', f'fps={FPS},crop={X1-X0}:{y1-y0}:{X0}:{y0},scale={w}:{h},format=gray', '-f', 'rawvideo', '-']
p = subprocess.Popen(cmd, stdout=subprocess.PIPE)
HIST = int(FPS * 1.0); SEARCH = int(0.035 * 2424 / S)
hist = []; tmpl = None; pos = None; res = []
k = 0
while True:
    buf = p.stdout.read(w * h)
    if len(buf) < w * h: break
    f = np.frombuffer(buf, np.uint8).reshape(h, w).astype(np.float32); t = k / FPS; k += 1
    hist.append(f); hist = hist[-HIST:]
    if len(hist) < HIST // 2: res.append((t, np.nan, np.nan, np.nan)); continue
    bg = np.median(np.stack(hist[::2]), axis=0)
    diff = np.abs(f - bg).mean(0)                       # per column: how much it differs from the empty track
    if tmpl is None:
        # find: the widest run of clearly-different columns (gaps <= 4 px)
        on = diff > max(18.0, np.percentile(diff, 60) * 2)
        xs = np.where(on)[0]
        if len(xs) < 20: res.append((t, np.nan, np.nan, np.nan)); continue
        runs = []; s0 = xs[0]; pr = xs[0]
        for x in xs[1:]:
            if x - pr > 4: runs.append((s0, pr)); s0 = x
            pr = x
        runs.append((s0, pr)); a, b = max(runs, key=lambda r: r[1] - r[0])
        if b - a < 0.04 * 2424 / S: res.append((t, np.nan, np.nan, np.nan)); continue
        tmpl = f[:, a:b + 1].copy(); pos = a
    tw = tmpl.shape[1]
    lo = max(0, pos - SEARCH); hi = min(w - tw, pos + SEARCH)
    if hi < lo: tmpl = None; res.append((t, np.nan, np.nan, np.nan)); continue
    scores = np.array([np.abs(f[:, x:x + tw] - tmpl).mean() for x in range(lo, hi + 1)])
    best = int(np.argmin(scores)); pos = lo + best; sc = float(scores[best])
    # how much better than the empty track at that spot (the bar must stand out from the background)
    bgsc = float(np.abs(bg[:, pos:pos + tw] - tmpl).mean())
    if sc < 0.6 * bgsc: tmpl = 0.9 * tmpl + 0.1 * f[:, pos:pos + tw]          # refresh slowly when sure
    elif sc > 0.9 * bgsc: tmpl = None                                          # lost: find again
    res.append((t, (X0 + (pos + tw / 2) * S) / 2424, tw * S / 2424, sc / max(bgsc, 1e-3)))
with open(out, 'w') as o:
    for r in res: o.write('%.3f\t%.4f\t%.4f\t%.3f\n' % r)
print('frames', len(res), 'tracked', sum(1 for r in res if r[1] == r[1]))

"""Prototype, part 1 (2026-12-03): follow the reel bar by its own picture (no colour rules).
Seeds a template from the first logged classic reading of each reel (stands in for "colour finds it once"),
then follows it by best match (mean abs RGB difference) within +-SEARCH of the last position, refreshing the
template slowly. Compares with the logged bar positions (where classic was right) frame by frame.
tune/.venv/bin/python tune/template_follow.py video.mp4 log rowTop rowBottom videoT0 'MM-DD HH:MM:SS.mmm' out.tsv"""
import sys, re, subprocess, bisect, numpy as np
from datetime import datetime
vid, logf, y0, y1, vt0, lt0, out = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4]), float(sys.argv[5]), sys.argv[6], sys.argv[7]
X0, X1, S, FPS = 783, 1641, 2, 30.0
W, H = 2424, 1080
T0 = datetime.strptime('2026-' + lt0, '%Y-%m-%d %H:%M:%S.%f').timestamp()
log = []
for l in open(logf, errors='ignore'):
    if 'FischReel' not in l or 'bar=' not in l: continue
    t = datetime.strptime('2026-' + l[:18], '%Y-%m-%d %H:%M:%S.%f').timestamp() - T0 + vt0
    src = re.search(r'src=(\S+)', l); src = src.group(1) if src else 'classic'
    log.append((t, float(re.search(r'bar=(\S+)', l).group(1)), float(re.search(r' w=(\S+)', l).group(1)), src,
                float(re.search(r'fish=(\S+)', l).group(1))))
lt = [x[0] for x in log]
# reels = runs of log lines with gaps < 1 s
reels = []; s = 0
for i in range(1, len(log) + 1):
    if i == len(log) or log[i][0] - log[i - 1][0] > 1.0: reels.append((log[s][0], log[i - 1][0])); s = i
w, h = (X1 - X0) // S, (y1 - y0) // S
cmd = ['ffmpeg', '-v', 'error', '-i', vid, '-vf', f'fps={FPS},crop={X1-X0}:{y1-y0}:{X0}:{y0},scale={w}:{h}', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-']
p = subprocess.Popen(cmd, stdout=subprocess.PIPE)
SEARCH = int(0.04 * W / S); n = w * h * 3; k = 0
tmpl = None; pos = None; cur = None; rows = []; lastfish = float('nan')
while True:
    buf = p.stdout.read(n)
    if len(buf) < n: break
    t = k / FPS; k += 1
    reel = next((r for r in reels if r[0] <= t <= r[1]), None)
    if reel is None: tmpl = None; cur = None; continue
    f = np.frombuffer(buf, np.uint8).reshape(h, w, 3).astype(np.float32)
    i = bisect.bisect_left(lt, t); near = [log[j] for j in (i - 1, i) if 0 <= j < len(log) and abs(log[j][0] - t) < 0.03]
    # Blank out the fish line (fill from its neighbours): it is the strongest feature in the band, so a
    # template that contains it follows the fish instead of the bar.
    fx = near[0][4] if near else lastfish
    if fx == fx:
        lastfish = fx; c0 = int((fx * W - X0) / S)
        a0, b0 = max(1, c0 - 7), min(w - 2, c0 + 7)
        for j in range(a0, b0 + 1):
            u = (j - a0 + 1) / (b0 - a0 + 2); f[:, j] = (1 - u) * f[:, a0 - 1] + u * f[:, b0 + 1]
    if cur != reel:                                   # new reel: seed from the first classic reading
        if not near or near[0][3] not in ('classic', 'find'): continue
        c, bw = near[0][1], near[0][2]
        a = int((c - bw / 2) * W - X0) // S; b = int((c + bw / 2) * W - X0) // S
        tw = b - a; pos = a; cur = reel
        bg = f.copy(); known = np.ones(w, bool); known[max(0, a - 3):b + 3] = False   # empty track: all but the bar
    # how different each column is from the empty track (unknown columns: assume "bar-like", 0.6 of the max)
    d = np.abs(f - bg).mean(axis=(0, 2))
    dk = d[known]; unk = 0.6 * (np.percentile(dk, 95) if dk.size else 1.0)
    d = np.where(known, d, unk)
    cs = np.concatenate([[0.0], np.cumsum(d)])
    lo = max(0, pos - SEARCH); hi = min(w - tw, pos + SEARCH)
    win = cs[lo + tw:hi + tw + 1] - cs[lo:hi + 1]          # the bar = the window that differs most
    pos = lo + int(np.argmax(win))
    # learn the empty track from every column the bar isn't on now
    m = np.ones(w, bool); m[max(0, pos - 3):pos + tw + 3] = False
    bg[:, m] = np.where(known[m][None, :, None], 0.9 * bg[:, m] + 0.1 * f[:, m], f[:, m]); known |= m
    sc = [float(win.max() / max(tw, 1))]; best = 0
    centre = (X0 + (pos + tw / 2) * S) / W
    rows.append((t, centre, near[0][1] if near else np.nan, near[0][3] if near else '-', float(sc[best])))
with open(out, 'w') as o:
    for r in rows: o.write('%.3f\t%.4f\t%.4f\t%s\t%.2f\n' % r)
r = [x for x in rows if x[2] == x[2] and x[3] == 'classic']
e = np.abs(np.array([x[1] - x[2] for x in r]))
print(f'reels {len(reels)}, followed frames {len(rows)}; vs classic readings ({len(r)} frames): '
      f'error median {np.median(e):.4f}, p90 {np.percentile(e, 90):.4f}, p99 {np.percentile(e, 99):.4f}, >0.02: {(e > 0.02).mean():.1%}')

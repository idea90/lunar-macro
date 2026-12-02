"""Ring-only SHAKE test for buttons hidden under the bait text: per centre, count spokes (of 32) that have a
light-grey ring pixel at r=85+-6. Vectorised. tune/.venv/bin/python tune/ring_relaxed.py img..."""
import sys, numpy as np
from PIL import Image
R, BAND, N = 85, 6, 32
Y0, Y1, X0, X1 = 680, 905, 700, 1800
def best(a):
    g = a.astype(np.int16); mn = g.min(2); mx = g.max(2); lum = g.sum(2)
    ring = (mn >= 120) & (mx - mn <= 30)
    h, w = Y1 - Y0, X1 - X0; total = np.zeros((h, w), np.int16)
    IN = 12
    for k in range(N):
        t = 2 * np.pi * k / N; sp = np.zeros((h, w), bool)
        for d in range(R - BAND, R + BAND + 1):
            dy = int(round(np.sin(t) * d)); dx = int(round(np.cos(t) * d))
            iy = int(round(np.sin(t) * (d - IN))); ix = int(round(np.cos(t) * (d - IN)))
            r = ring[Y0 + dy:Y1 + dy, X0 + dx:X1 + dx]
            darker = lum[Y0 + iy:Y1 + iy, X0 + ix:X1 + ix] < lum[Y0 + dy:Y1 + dy, X0 + dx:X1 + dx] - 150
            sp |= r & darker
        total += sp
    i = np.unravel_index(np.argmax(total), total.shape)
    return int(total[i]), X0 + i[1], Y0 + i[0]
for f in sys.argv[1:]:
    try: a = np.asarray(Image.open(f).convert('RGB'))
    except Exception: continue
    if a.shape[:2] != (1080, 2424): continue
    print(f.split('/')[-1], *best(a))

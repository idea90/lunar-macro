"""Make an icon PNG's solid white corners transparent (some exports have them; art/icon.png doesn't).
Flood-fills near-white from the 4 corners, then gives the edge pixels a soft alpha from how much white
is mixed into them. tune/.venv/bin/python tune/icon_corners.py in.png out.png"""
import sys, numpy as np
from PIL import Image
from collections import deque
im = Image.open(sys.argv[1]).convert('RGB'); im = im.resize((max(im.size),) * 2, Image.LANCZOS)
a = np.array(im).astype(int); n = a.shape[0]; mn = a.min(2)
bg = np.zeros((n, n), bool); q = deque()
for c in [(0, 0), (0, n - 1), (n - 1, 0), (n - 1, n - 1)]:
    if mn[c] >= 200: bg[c] = True; q.append(c)
while q:
    y, x = q.popleft()
    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        yy, xx = y + dy, x + dx
        if 0 <= yy < n and 0 <= xx < n and not bg[yy, xx] and mn[yy, xx] >= 200: bg[yy, xx] = True; q.append((yy, xx))
alpha = np.where(bg, 0, 255).astype(float); rgb = a.astype(float)
edge = np.zeros((n, n), bool)
edge[1:-1, 1:-1] = (~bg[1:-1, 1:-1]) & (bg[:-2, 1:-1] | bg[2:, 1:-1] | bg[1:-1, :-2] | bg[1:-1, 2:])
for _ in range(2):   # two pixel rings of soft edge
    for y, x in zip(*np.where(edge)):
        cy = int(np.clip(y + np.sign(n / 2 - y) * 5, 0, n - 1)); cx = int(np.clip(x + np.sign(n / 2 - x) * 5, 0, n - 1))
        C = a[cy, cx].astype(float); px = a[y, x].astype(float)
        al = float(np.clip(((255 - px) / np.maximum(255 - C, 1)).mean(), 0, 1)) if (255 - C).max() > 8 else 1.0
        alpha[y, x] = min(alpha[y, x], al * 255)
        if al > 0.05: rgb[y, x] = np.clip((px - (1 - al) * 255) / al, 0, 255)
    done = alpha < 255
    nxt = np.zeros((n, n), bool)
    nxt[1:-1, 1:-1] = (~done[1:-1, 1:-1]) & (edge[:-2, 1:-1] | edge[2:, 1:-1] | edge[1:-1, :-2] | edge[1:-1, 2:])
    edge = nxt
Image.fromarray(np.dstack([rgb, alpha]).astype(np.uint8), 'RGBA').save(sys.argv[2], optimize=True)
left = (mn >= 235) & (alpha > 200)
print(sys.argv[2], 'removed', int(bg.sum()), 'px; white left in corners:', int(left[:300, :300].sum() + left[-300:, -300:].sum()))

"""Offline check of the reel-bar test (MacroService.readReelRaw) on screenshots.
Old: count bright pixels across the reel row. New: one continuous bright run + dark track around it.
tune/.venv/bin/python tune/reel_check.py [--grid out.png] img..."""
import sys, numpy as np
from PIL import Image
W, H = 2424, 1080
Y = int(0.819 * H); X0 = int(0.323 * W); X1 = int(0.677 * W)
FISH = [((0x43, 0x4B, 0x5B), 20), ((0, 0, 0), 12)]
UP, DOWN = int(0.014 * H), int(0.037 * H)

def isfish(c): return any(all(abs(int(c[i]) - col[i]) <= tol for i in range(3)) for col, tol in FISH)

def check(a):
    row = a[Y, X0:X1 + 1].astype(int); s = row.sum(1)
    fish = [i for i in range(len(row)) if isfish(row[i]) and isfish(a[Y - UP, X0 + i]) and isfish(a[Y + DOWN, X0 + i])]
    bar = (s > 215) & ~np.isin(np.arange(len(row)), fish)
    old = len(fish) > 0 and bar.sum() >= 0.03 * W and bar.sum() < 0.97 * (X1 - X0)
    # new: longest run of bar pixels, gaps up to 16 px (fish line, arrows on the bar)
    best = (0, 0, 0); start = None; last = None
    fishset = set(fish)
    for i in range(len(row)):
        if bar[i]:
            if start is None or i - last > 16: start = i
            last = i
        elif i in fishset and start is not None and i - last <= 16:
            last = i                      # a fish inside the bar continues the run (app: readReelRaw)
        else:
            continue
        if last - start > best[0]: best = (last - start, start, last)
    run, a0, a1 = best
    rest = np.ones(len(row), bool); rest[a0:a1 + 1] = False
    fill = (bar[a0:a1 + 1].sum() + sum(1 for i in fishset if a0 <= i <= a1)) / max(1, run + 1)            # solid bar ~0.95, text ~0.5
    barlum = np.median(s[a0:a1 + 1][bar[a0:a1 + 1]]) if run else 0
    dark_rest = (s[rest] < 0.6 * barlum).mean() if rest.any() else 1.0   # track clearly darker than the bar
    new = old and run >= 0.03 * W and run < 0.97 * (X1 - X0) and fill >= 0.85 and dark_rest >= 0.7
    return old, new, run / W, dark_rest, fill

if __name__ == '__main__':
    files = [f for f in sys.argv[1:] if not f.startswith('--') and not f.endswith('grid.png')]
    grid = sys.argv[sys.argv.index('--grid') + 1] if '--grid' in sys.argv else None
    acc = []
    for f in files:
        try: a = np.asarray(Image.open(f).convert('RGB'))
        except Exception: continue
        if a.shape[:2] != (H, W): continue
        old, new, run, dr, fill = check(a)
        if old or new: print(f.split('/')[-1], 'old' if old else '   ', 'NEW' if new else '   ', 'run %.3f dark_rest %.2f fill %.2f' % (run, dr, fill))
        if old: acc.append((f, new))
    if grid and acc:
        tiles = [Image.open(f).convert('RGB').crop((X0 - 40, Y - 45, X1 + 40, Y + 45)).resize((440, 46)) for f, _ in acc[:24]]
        g = Image.new('RGB', (440, 50 * len(tiles)), 'white')
        for i, t in enumerate(tiles): g.paste(t, (0, 50 * i))
        g.save(grid)

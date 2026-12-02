"""Offline replay of the SHAKE detector (MacroService.findShake) on screenshots.
python3 shake_replay.py [--new] img.png[:x,y] ...   (x,y = where SHAKE really is, to score it)"""
import sys, math
sys.path.insert(0, __file__.rsplit('/', 1)[0])
from png_px import load

NEW = '--new' in sys.argv
RING_MIN, INSIDE_MAX, RING_HITS = 120, 95, 12
N = 16; COS = [math.cos(i * 2 * math.pi / N) for i in range(N)]; SIN = [math.sin(i * 2 * math.pi / N) for i in range(N)]

def run(path):
    w, h, bpp, rows = load(path)
    def px(x, y):
        o = x * bpp; r = rows[y]; return r[o], r[o + 1], r[o + 2]
    def bright(c): lo = min(c); return lo >= RING_MIN and max(c) - lo <= 30
    def dark_abs(c): return max(c) <= INSIDE_MAX
    r = int(0.079 * h); band = 6; inner = int(r * 0.55); diag = int(r * 0.85 * 0.707)
    margin = r + band + 6; coarse = 8
    def ring_lum(cx, cy):   # brightest point on the ring per spoke, averaged
        s = 0
        for i in range(0, N, 4):
            s += max(sum(px(cx + int(COS[i] * d), cy + int(SIN[i] * d))) for d in range(r - band, r + band + 1)) / 3
        return s / 4
    if '--reldark' in sys.argv:
        # Relative darkness: inside must be clearly darker than the white ring (works over bright sky).
        def make_dark(cx, cy):
            lim = min(INSIDE_MAX + 60, ring_lum(cx, cy) * 0.62)
            return lambda c: max(c) <= max(INSIDE_MAX, lim)
    else:
        make_dark = lambda cx, cy: dark_abs
    def ringAt(cx, cy):
        hits = 0
        for i in range(N):
            if any(bright(px(cx + int(COS[i] * d), cy + int(SIN[i] * d))) for d in range(r - band, r + band + 1)): hits += 1
            elif i + 1 - hits > N - RING_HITS: return False
        return hits >= RING_HITS
    def insideDark(cx, cy, dark):
        pts = [(0, -inner), (0, inner), (-diag, -diag), (diag, diag), (diag, -diag), (-diag, diag)]
        return sum(dark(px(cx + a, cy + b)) for a, b in pts) >= 4
    def darkBand(cx, cy, dark):
        rr = r * 0.8; return sum(dark(px(cx + int(COS[i] * rr), cy + int(SIN[i] * rr))) for i in range(N)) >= 13
    def ringCross(cx, cy):
        miss = 0
        for dx, dy in ((0, -1), (0, 1), (-1, 0), (1, 0)):
            if not any(bright(px(cx + dx * d, cy + dy * d)) for d in range(r - band, r + band + 1)):
                miss += 1
                if miss > 1: return False
        return True
    cast = (0.809, 0.699); ign_dist = (0.012 if NEW else 0.05) * w
    minY = int((0.10 if NEW else 0.13) * h); maxY = min(h - margin, int(0.84 * h))
    for cy in range(max(margin, minY), maxY, coarse):
        for cx in range(margin, w - margin, coarse):
            if cx < 0.06 * w and 0.2 * h < cy < 0.45 * h: continue   # our own floating bar
            dark = make_dark(cx, cy) if NEW else dark_abs
            if not insideDark(cx, cy, dark) or not ringCross(cx, cy): continue
            best = None
            for dy in range(-coarse, coarse + 1, 2):
                for dx in range(-coarse, coarse + 1, 2):
                    if insideDark(cx + dx, cy + dy, dark) and ringAt(cx + dx, cy + dy): best = (cx + dx, cy + dy); break
                if best: break
            if not best: continue
            bx, by = best; right = bx
            while right + 2 <= cx + coarse and ringAt(right + 2, by): right += 2
            mx = (bx + right) // 2
            if not darkBand(mx, by, dark): continue
            if math.hypot(mx - cast[0] * w, by - cast[1] * h) < ign_dist: continue
            if math.hypot(mx - 0.876 * w, by - 0.866 * h) < 0.05 * w: continue
            return mx, by
    return None

for a in sys.argv[1:]:
    if a.startswith('--'): continue
    path, _, want = a.partition(':')
    got = run(path)
    verdict = ''
    if want:
        wx, wy = map(int, want.split(','))
        verdict = 'MISS' if got is None else ('ok' if math.hypot(got[0] - wx, got[1] - wy) < 40 else 'WRONG SPOT')
    else:
        verdict = 'found (no SHAKE expected?)' if got else 'none'
    print(f"{path.rsplit('/', 1)[-1]:12s} got={got} {verdict}")

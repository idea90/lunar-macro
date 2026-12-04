"""Offline prototype of the SHAKE-word detector: find the pure-white letters of "SHAKE".
tune/.venv/bin/python shake_word.py make <png> <cx> <cy>     -> writes tune/shake_template.txt
tune/.venv/bin/python shake_word.py find <png>...            -> prints matches"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from PIL import Image

def load(path):
    """(w, h, bytes-per-pixel, rows): rows[y][x*3:x*3+3] = RGB."""
    im = Image.open(path).convert('RGB'); w, h = im.size; b = im.tobytes()
    return w, h, 3, [b[y * w * 3:(y + 1) * w * 3] for y in range(h)]
TPL = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'shake_template.txt')
WHITE = 235

def make(path, cx, cy):
    w, h, bpp, rows = load(path)
    px = lambda x, y: rows[y][x * bpp: x * bpp + 3]
    pts = [(x, y) for y in range(cy - 40, cy + 41) for x in range(cx - 80, cx + 81) if min(px(x, y)) >= WHITE]
    x0 = min(p[0] for p in pts); y0 = min(p[1] for p in pts); x1 = max(p[0] for p in pts); y1 = max(p[1] for p in pts)
    with open(TPL, 'w') as f:
        f.write(f"{x1 - x0 + 1} {y1 - y0 + 1}\n")
        for y in range(y0, y1 + 1):
            f.write(''.join('#' if min(px(x, y)) >= WHITE else '.' for x in range(x0, x1 + 1)) + '\n')
    print('template', x1 - x0 + 1, 'x', y1 - y0 + 1, len(pts), 'white px')

def read_tpl():
    lines = open(TPL).read().split('\n')
    tw, th = map(int, lines[0].split()); grid = lines[1:1 + th]
    on = [(x, y) for y in range(th) for x in range(tw) if grid[y][x] == '#']
    # "off" points: clearly away from any stroke (no '#' within 2 px), i.e. the dark fill between letters
    def near(x, y): return any(0 <= y + dy < th and 0 <= x + dx < tw and grid[y + dy][x + dx] == '#' for dy in range(-2, 3) for dx in range(-2, 3))
    off = [(x, y) for y in range(0, th, 2) for x in range(0, tw, 2) if not near(x, y)]
    return tw, th, on, off

def find(path, tw, th, on, off, verbose=False):
    w, h, bpp, rows = load(path)
    def white(x, y):
        if x < 0 or y < 0 or x >= w or y >= h: return False
        o = x * bpp; r = rows[y]; return r[o] >= WHITE and r[o + 1] >= WHITE and r[o + 2] >= WHITE
    CX, CY = 4, 3                       # cell = 4 px wide (every px read... every 2nd) x 3 px tall (one row read)
    y0, y1 = int(0.08 * h), int(0.86 * h)
    gw, gh = w // CX, (y1 - y0) // CY
    G = [[0] * gw for _ in range(gh)]
    for gy in range(gh):
        y = y0 + gy * CY; r = rows[y]
        row = G[gy]
        for x in range(0, gw * CX, 2):
            o = x * bpp
            if r[o] >= WHITE and r[o + 1] >= WHITE and r[o + 2] >= WHITE: row[x // CX] += 1
    # integral image
    I = [[0] * (gw + 1) for _ in range(gh + 1)]
    for gy in range(gh):
        acc = 0
        for gx in range(gw):
            acc += G[gy][gx]; I[gy + 1][gx + 1] = I[gy][gx + 1] + acc
    def box(a, b, c, d):   # cells [a,c) x [b,d)
        a = max(a, 0); b = max(b, 0); c = min(c, gw); d = min(d, gh)
        if a >= c or b >= d: return 0
        return I[d][c] - I[b][c] - I[d][a] + I[b][a]
    bw, bh = -(-tw // CX), -(-th // CY); pad = 4
    expect = len(on) / CY / 2          # sampled whites expected inside the word box
    cands = []
    for gy in range(0, gh - bh):
        for gx in range(0, gw - bw):
            sin = box(gx, gy, gx + bw, gy + bh)
            if sin < 0.6 * expect: continue
            frame = box(gx - pad, gy - pad, gx + bw + pad, gy + bh + pad) - sin
            if frame > 0.25 * sin: continue
            cands.append((sin, gx, gy))
    cands.sort(reverse=True)
    out = []; used = []
    for sin, gx, gy in cands:
        ox0 = gx * CX; oy0 = y0 + gy * CY
        if any(abs(ox0 - ux) < tw and abs(oy0 - uy) < th for ux, uy in used): continue
        used.append((ox0, oy0))
        if len(used) > 8: break
        best = None
        for oy in range(oy0 - 4, oy0 + 5):
            for ox in range(ox0 - 5, ox0 + 6):
                quick = sum(white(ox + x, oy + y) for x, y in on[::4])
                if quick < 0.6 * len(on[::4]): continue
                hit = sum(white(ox + x, oy + y) for x, y in on) / len(on)
                bad = sum(white(ox + x, oy + y) for x, y in off) / len(off)
                sc = hit - 2 * bad
                if best is None or sc > best[0]: best = (sc, hit, bad, ox + tw // 2, oy + th // 2)
        if verbose: print('   cand', sin, ox0, oy0, best)
        if best and best[1] >= 0.80 and best[2] <= 0.05: out.append(best)
    return out

if __name__ == '__main__':
    if sys.argv[1] == 'make': make(sys.argv[2], int(sys.argv[3]), int(sys.argv[4]))
    else:
        t = read_tpl(); v = '-v' in sys.argv
        for p in sys.argv[2:]:
            if p.startswith('-'): continue
            r = find(p, *t, verbose=v)
            print(os.path.basename(p), [(round(s[1], 2), round(s[2], 2), s[3], s[4]) for s in r])

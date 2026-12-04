"""Colour-free reel reader prototype (idea from Solar Fishing's "line mode", own implementation).
A vertical line = a column whose horizontal brightness step is strong in most rows of a thin band across the
bar. The bar's two ends and the fish line show up as lines; colours don't matter.
    tune/.venv/bin/python tune/line_reader.py   (runs on tune/reel_cases/*.rgb)
"""
import glob, struct, sys, numpy as np

def load(p):
    b = open(p, 'rb').read(); w, h = struct.unpack('>ii', b[:8])
    return np.frombuffer(b[8:], np.uint8).reshape(h, w, 3)

def lines(img, y0f, y1f, xs=0.315, xe=0.685, step=8, density=0.8):
    h, w, _ = img.shape
    band = img[int(y0f * h):int(y1f * h), int(xs * w):int(xe * w)].astype(int).sum(2)   # brightness R+G+B
    d = np.abs(band[:, 2:] - band[:, :-2])                    # horizontal step, 2 px apart
    col = (d > step * 3).mean(0)                               # share of rows with a step here
    cols = np.where(col >= density)[0] + 1
    out = []
    for c in cols:
        if out and c - out[-1][-1] <= 2: out[-1].append(c)
        else: out.append([c])
    x0 = int(xs * w)
    return [((g[0] + g[-1]) / 2 + x0) / w for g in out]

if __name__ == '__main__':
    for p in sorted(glob.glob('/home/idea/fisch-macro/tune/reel_cases/*.rgb')):
        img = load(p)
        for band in ((0.826, 0.846),):
            L = lines(img, *band)
            print(f"{p.split('/')[-1][:-4]:28s} {len(L):2d} lines: " + ' '.join(f'{x:.3f}' for x in L))

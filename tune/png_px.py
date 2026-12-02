"""Tiny PNG pixel reader (no Pillow on this laptop). python3 png_px.py file.png x,y [x,y ...]"""
import sys, zlib, struct
def load(path):
    d = open(path, 'rb').read(); pos = 8; idat = b''; w = h = 0
    while pos < len(d):
        n, t = struct.unpack('>I4s', d[pos:pos + 8]); c = d[pos + 8:pos + 8 + n]; pos += 12 + n
        if t == b'IHDR': w, h, bd, ct = struct.unpack('>IIBB', c[:10]); bpp = {2: 3, 6: 4}[ct]
        elif t == b'IDAT': idat += c
    raw = zlib.decompress(idat); stride = w * bpp; rows = []; prev = bytearray(stride); i = 0
    for _ in range(h):
        f = raw[i]; line = bytearray(raw[i + 1:i + 1 + stride]); i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0; b = prev[x]; c = prev[x - bpp] if x >= bpp else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + b) & 255
            elif f == 3: line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c; pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(line); prev = line
    return w, h, bpp, rows
def px(img, x, y):
    w, h, bpp, rows = img; o = x * bpp; return tuple(rows[y][o:o + 3])
if __name__ == '__main__':
    img = load(sys.argv[1])
    for p in sys.argv[2:]:
        x, y = map(int, p.split(',')); print(p, '%02X%02X%02X' % px(img, x, y))

"""Turn a square app-icon PNG (rounded-square artwork) into an Android adaptive icon.
Writes mipmap-*/ic_launcher_foreground.png (artwork at 74% of the 108dp layer by default, so it fits the Pixel's circle
mask) and drawable/ic_launcher_background.xml (vertical gradient from the artwork's top/bottom colours).
tune/.venv/bin/python tune/make_icon.py icon.png android/app/src/main/res [scale]   (src/debug/res for the debug build)
scale: share of the layer the artwork fills, default 0.74. Icons with a corner badge need <= 0.64 (debug: 0.62)
so the badge isn't cut by the circle mask."""
import sys, os
from PIL import Image
src, res = sys.argv[1], sys.argv[2]
scale = float(sys.argv[3]) if len(sys.argv) > 3 else 0.74
im = Image.open(src).convert('RGBA')
im = im.resize((max(im.size),) * 2, Image.LANCZOS)          # squash-free if it was exported slightly off-square
W = im.size[0]
top = im.getpixel((W // 2, 10))[:3]; bot = im.getpixel((W // 2, W - 11))[:3]
for d, px in {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}.items():
    os.makedirs(f'{res}/mipmap-{d}', exist_ok=True)
    c = Image.new('RGBA', (px, px), (0, 0, 0, 0)); a = round(px * scale)
    c.alpha_composite(im.resize((a, a), Image.LANCZOS), ((px - a) // 2, (px - a) // 2))
    c.save(f'{res}/mipmap-{d}/ic_launcher_foreground.png', optimize=True)
os.makedirs(f'{res}/drawable', exist_ok=True)
open(f'{res}/drawable/ic_launcher_background.xml', 'w').write(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- App icon background: the artwork's own gradient (made by tune/make_icon.py from {os.path.basename(src)}). -->
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <gradient android:angle="270" android:startColor="#{'%02X%02X%02X' % top}" android:endColor="#{'%02X%02X%02X' % bot}" />
</shape>
''')
print('icon', src, '->', res, 'gradient', top, bot)

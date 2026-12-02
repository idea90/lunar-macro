# SHAKE simulation

Pastes a modelled SHAKE button (60% black fill, ~2 px 72% white ring at r=86, pure-white letters from
`ShakeTemplate`) at a 21x18 grid over each background in `bg/`. The game UI drawn above SHAKE (the hotbar,
and outlined bait text) is put back on top. Then the app's real `ShakeDetector` runs on each composite.

    cd android && ./gradlew testDebugUnitTest --tests '*ShakeSimTest*'

Output: `report.txt` (grid per background: `#` word, `r` ring, `h` hidden fallback, `X` wrong spot,
`.` missed) and `*_map.rgb` (convert with Pillow, see below).

Backgrounds are raw RGB files (8-byte big-endian w,h header, then RGB bytes), because the Android test
classpath has no ImageIO. Make one from a screenshot without a SHAKE on it:

    tune/.venv/bin/python -c "import struct,sys;from PIL import Image;im=Image.open(sys.argv[1]).convert('RGB');open(sys.argv[2],'wb').write(struct.pack('>II',*im.size)+im.tobytes())" shot.png tune/shake_sim/bg/name.rgb

Result 2026-12-02 (8 backgrounds, 3024 positions): word 2995, ring 12, hidden 5, wrong 0, missed 12.
The misses are directly under "Touch To Open" / the "Current Bait" line, where the text covers the letters.

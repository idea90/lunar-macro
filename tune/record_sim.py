"""Record Breaker check: replay RecordWatch's rule on a video (half res ok). Prints disc spans, the yellow target,
and when/where it would tap. Usage: record_sim.py video.mp4 fps [leadMs]"""
import subprocess, sys, numpy as np, math
vid, fps = sys.argv[1], float(sys.argv[2]); lead = float(sys.argv[3]) if len(sys.argv) > 3 else 80
W, H = 1212, 540
CX, CY, RR, RD = 0.5 * W, 0.4074 * H, 0.1445 * H, 0.09 * H
A = np.radians(np.arange(0, 360, 2))
ox, oy, cw, ch = 406, 70, 400, 300
xs = (CX + RR * np.cos(A) - ox).astype(int); ys = (CY + RR * np.sin(A) - oy).astype(int)
xd = (CX + RD * np.cos(A) - ox).astype(int); yd = (CY + RD * np.sin(A) - oy).astype(int)
def cmean(deg): return math.degrees(math.atan2(np.sin(np.radians(deg)).mean(), np.cos(np.radians(deg)).mean())) % 360
p = subprocess.Popen(["ffmpeg", "-v", "error", "-threads", "1", "-i", vid, "-vf", f"crop={cw}:{ch}:{ox}:{oy}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], stdout=subprocess.PIPE)
n = cw * ch * 3; prev_due = None; i = 0; on = 0; hist = []; tapped = False; gone = 0; target = None
while True:
    buf = p.stdout.read(n)
    if len(buf) < n: break
    f = np.frombuffer(buf, np.uint8).reshape(ch, cw, 3)
    ring = f[ys, xs].astype(int); r, g, b = ring[:, 0], ring[:, 1], ring[:, 2]
    inner = f[yd, xd].astype(int)
    pink = (r >= 190) & (g <= 120) & (b >= 110); yel = (r >= 200) & (g >= 170) & (b <= 140); wht = (r >= 200) & (g >= 200) & (b >= 200)
    darkin = (inner.sum(1) <= 200).mean()
    disc = pink.sum() >= 10 and darkin >= 0.5
    t = i / fps
    if disc:
        gone = 0
        if on == 0: print(f"{t:6.2f}s disc on (pink {pink.sum()}, dark {darkin:.2f})")
        on += 1
        if yel.sum() >= 3: target = cmean(np.degrees(A[yel]))
        elif target is None: target = cmean(np.degrees(A[pink]))
        if 0 < wht.sum() <= 8:
            hist.append((t, cmean(np.degrees(A[wht])))); hist = hist[-5:]
        if on == 1: since = t
        if not tapped and t - since >= 0.2 and len(hist) >= 5 and hist[0][0] >= since + 0.1 and t - hist[-1][0] < 0.05:
            ts = np.array([h[0] for h in hist]); un = np.unwrap(np.radians([h[1] for h in hist]))
            k, c = np.polyfit(ts, np.degrees(un), 1); res = np.abs(np.degrees(un) - (k * ts + c)).max()
            sp = k; a2 = hist[-1][1]
            if 120 <= sp <= 1500 and res <= 8:
                d = (target - a2) % 360
                due = d / sp * 1000 - lead          # ms until the tap should go
                ok = prev_due is not None and prev_due > 0 and d <= 330
                prev_due = due
                if ok and due <= 1000 / fps / 2:
                    print(f"{t:6.2f}s TAP marker {a2:5.1f} speed {sp:4.0f}/s target {target:5.1f} -> lands at ~{(a2 + sp * lead / 1000) % 360:5.1f}")
                    tapped = True
    else:
        if on:
            gone += 1
            if gone >= 10:
                print(f"{t:6.2f}s disc off after {on} frames"); on = 0; hist = []; tapped = False; target = None; prev_due = None
    i += 1

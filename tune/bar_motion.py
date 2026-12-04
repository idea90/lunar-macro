"""Offline check for BarTracker's input proof and physics prediction, on FischReel logs (bar, w, hold per frame).
tune/.venv/bin/python tune/bar_motion.py log..."""
import sys, re
from datetime import datetime
LAT = 0.10; AH, AR = 0.47, 0.56
pat = re.compile(r'^(\d\d-\d\d \d\d:\d\d:\d\d\.\d+) .*FischReel.* bar=([\d.]+) w=([\d.]+) .*hold=(true|false)')
def rounds(path):
    cur, last = [], None
    for line in open(path, errors='ignore'):
        m = pat.match(line)
        if not m: continue
        t = datetime.strptime('2026-' + m[1], '%Y-%m-%d %H:%M:%S.%f').timestamp()
        if last is not None and t - last > 1.0 and cur: yield cur; cur = []
        cur.append((t, float(m[2]), float(m[3]), m[4] == 'true')); last = t
    if cur: yield cur

def held_at(r, t):          # hold state we were sending at time t
    h = None
    for (ti, _, _, hi) in r:
        if ti > t: break
        h = hi
    return h

tot_ag = tot_n = 0; first_ok = first_n = 0; pred_err = []
for path in sys.argv[1:]:
    for r in rounds(path):
        if len(r) < 30: continue
        ag = n = 0
        for i in range(2, len(r)):
            (t0, b0, w, _), (t1, b1, _, _), (t2, b2, _, _) = r[i-2], r[i-1], r[i]
            if t2 - t1 <= 0 or t1 - t0 <= 0: continue
            # near a track end the bar can't move: skip (track 0.323..0.677)
            if b1 - w/2 < 0.333 or b1 + w/2 > 0.667: continue
            acc = (b2 - b1)/(t2 - t1) - (b1 - b0)/(t1 - t0)
            if abs(acc) < 1e-4: continue
            h = held_at(r, t1 - LAT)
            if h is None: continue
            ok = (acc > 0) == h; ag += ok; n += 1
            if t2 - r[0][0] < 0.4: first_ok += ok; first_n += 1
            # one-frame physics prediction from b0,b1 and hold
            v = (b1 - b0)/(t1 - t0); dt = t2 - t1
            p = b1 + v*dt + 0.5*(AH if h else -AR)*dt*dt
            pred_err.append(abs(p - b2))
        tot_ag += ag; tot_n += n
        print(f"{path.split('/')[-1]:24} round {datetime.fromtimestamp(r[0][0]).strftime('%H:%M:%S')} frames {len(r):4} agree {ag}/{n} = {ag/max(n,1):.0%}")
pred_err.sort()
print(f"ALL agree {tot_ag}/{tot_n} = {tot_ag/max(tot_n,1):.0%}; first 0.4 s {first_ok}/{first_n}")
if pred_err: print("1-frame prediction error: median %.4f  p90 %.4f  p99 %.4f" % (pred_err[len(pred_err)//2], pred_err[int(.9*len(pred_err))], pred_err[int(.99*len(pred_err))]))

# ---- How often would BarTracker (smart) overrule the classic reading? Replays its accept rule on the
# logged classic readings: within JUMP of the physics prediction and WIDTH_TOL of the median of the last
# 9 widths, else the prediction for up to GAP s, then accept classic again ("refind").
def override_rate(r, JUMP=0.03, WIDTH_TOL=0.015, GAP=0.15, xs=0.323, xe=0.677):
    widths = []; acc = []; bar = vel = None; good = last = None; width = 0; over = refind = 0
    for (t, b, w, h) in r:
        if bar is None: bar, vel, good, last, width = b, 0.0, t, t, w; widths.append(w); continue
        dt = t - last; last = t
        # physics prediction (hold state latency ago ~ use logged hold of the frame LAT earlier)
        hh = held_at(r, t - LAT); p = bar; v = vel; s = 0.0
        while s < dt:
            st = min(0.005, dt - s); v += (AH if hh else -AR) * st; p += v * st; s += st
            lo, hi = xs + width / 2, xe - width / 2
            if p < lo: p, v = lo, 0
            if p > hi: p, v = hi, 0
        wl = sorted(widths)[len(widths) // 2] if len(widths) >= 3 else None
        if t - good <= GAP and abs(b - p) > JUMP:          # position only: the width really changes (bar grows in at round start)
            over += 1; bar, vel = p, v; continue
        if t - good > GAP: refind += 1
        if t - good > GAP: acc.clear()                     # searching afresh: old samples don't count
        acc.append((t, b)); acc[:] = acc[-4:]
        # speed = slope over accepted readings only (never against a predicted position)
        vel = (acc[-1][1] - acc[0][1]) / (acc[-1][0] - acc[0][0]) if len(acc) >= 2 and acc[-1][0] > acc[0][0] else 0.0
        bar = b; width = w; good = t
        widths.append(w); widths[:] = widths[-9:]
    return over, refind


"""Offline reel simulator: replays fish paths from a FischReel log against a model of the bar.

Bar model (measured 2026-12-02): holding accelerates right at aHold, releasing accelerates
left at aRel, input takes LAT seconds to act, walls stop the bar. Used to compare controllers.
    python3 reel_sim.py reel_2026-12-02.log
"""
import re, sys, random, statistics as st

A_HOLD, A_REL = 0.47, 0.56
X0, X1, W = 0.323, 0.677, 0.113
DT = 0.017

def load(log):
    rows, reel = [], -1
    for line in open(log):
        if 'reel (profile' in line: reel += 1
        m = re.search(r'(\d\d):(\d\d):(\d\d\.\d+) D/FischReel.*fish=([\d.]+).*bar=([\d.]+) w=([\d.]+)', line)
        if m and reel >= 0:
            rows.append((reel, int(m[1]) * 3600 + int(m[2]) * 60 + float(m[3]), float(m[4]), float(m[5]), float(m[6])))
    paths = []
    for k in range(reel + 1):
        R = [r for r in rows if r[0] == k and r[4] < 0.2]
        if len(R) < 50: continue
        s = next(i for i, r in enumerate(R) if abs(r[3] - 0.5) > 0.002)
        paths.append([(r[1], r[2]) for r in R[s:]])
    return paths


class BangBang:
    """The current app controller (brake-early bang-bang)."""
    def __init__(s, ah=0.47, ar=0.56, lat=0.08, smooth=0.5): s.ah, s.ar, s.lat, s.sm = ah, ar, lat, smooth
    def reset(s): s.est, s.prev = 0.0, None
    def step(s, fish, bar, now):
        if s.prev is not None: s.est += s.sm * ((bar - s.prev) / DT - s.est)
        s.prev = bar; v = s.est; e = fish - bar
        if e > 0: return e > (v * v / (2 * s.ar) + v * s.lat if v > 0 else 0)
        return -e <= (v * v / (2 * s.ah) - v * s.lat if v < 0 else 0)


class Pulse:
    """Predict the bar LAT ahead from the inputs already sent, then pick a duty cycle that gives the
    wanted acceleration (PD) and turn it into hold/release pulses with a minimum length.
    Far from the fish it falls back to brake-early bang-bang."""
    def __init__(s, ah=0.47, ar=0.56, lat=0.10, kp=20.0, kd=6.0, minPulse=0.05, far=0.25, smooth=0.5):
        s.ah, s.ar, s.lat, s.kp, s.kd, s.minP, s.far, s.sm = ah, ar, lat, kp, kd, minPulse, far, smooth
        s.bb = BangBang(ah, ar, lat, smooth)
    def reset(s):
        s.est, s.prev, s.hist, s.acc, s.out, s.since, s.hover = 0.0, None, [], 0.0, False, 1.0, False
        s.bb.reset()
    def step(s, fish, bar, now):
        if s.prev is not None: s.est += s.sm * ((bar - s.prev) / DT - s.est)
        s.prev = bar
        # Forward-predict over the inputs still "in flight".
        p, v = bar, s.est
        s.hist = [(t, h) for t, h in s.hist if now - t < s.lat + 0.05]
        tt = now - s.lat
        while tt < now:
            h = next((hh for t, hh in reversed(s.hist) if t <= tt), s.out)
            a = s.ah if h else -s.ar
            p += v * DT + 0.5 * a * DT * DT; v += a * DT; tt += DT
        p = min(max(p, X0 + W / 2), X1 - W / 2)
        e = fish - p
        stopDist = abs(v) * v / (2 * (s.ar if v > 0 else s.ah))
        # Hysteresis between hover (PWM) and chase (bang-bang).
        farNow = abs(e - stopDist) > s.far * W * (1.0 if s.hover else 0.8)
        s.hover = not farNow
        if not s.hover:
            want = s.bb.step(fish, bar, now); s.acc = 0.0
        else:
            s.bb.step(fish, bar, now)
            aDes = s.kp * e - s.kd * v
            duty = min(max((aDes + s.ar) / (s.ah + s.ar), 0.0), 1.0)
            s.acc += duty - (1.0 if s.out else 0.0)
            s.acc = min(max(s.acc, -1.5), 1.5)
            want = s.acc > 0
        s.since += DT
        if want != s.out and s.since >= s.minP:
            s.out = want; s.since = 0.0
        s.hist.append((now, s.out))
        return s.out


def run(path, ctl, lat=0.10, seed=0):
    rnd = random.Random(seed); ctl.reset()
    pos, vel, hist = 0.5, 0.0, []
    ft = [p[0] for p in path]; fx = [p[1] for p in path]
    t, t1, i = ft[0], ft[-1], 0
    errs, inside, sw, last = [], 0, 0, False
    while t < t1:
        while i < len(ft) - 1 and ft[i + 1] <= t: i += 1
        fish = fx[i]
        meas = round(pos * 2424 + rnd.gauss(0, 0.7)) / 2424
        hold = ctl.step(fish, meas, t)
        sw += hold != last; last = hold
        hist.append((t, hold)); hist = hist[-40:]
        applied = next((h for tt, h in reversed(hist) if tt <= t - lat), False)
        vel += (A_HOLD if applied else -A_REL) * DT; pos += vel * DT
        if pos < X0 + W / 2: pos, vel = X0 + W / 2, max(vel, 0)
        if pos > X1 - W / 2: pos, vel = X1 - W / 2, min(vel, 0)
        reach = min(max(fish, X0 + W / 2), X1 - W / 2); errs.append(abs(reach - pos)); inside += abs(fish - pos) < W / 2
        t += DT
    n = len(errs)
    return inside / n, st.mean(errs), sw / (t1 - ft[0])


def score(paths, ctl, lat):
    res = [run(p, ctl, lat, s) for p in paths for s in range(4)]
    return [st.mean(r[i] for r in res) for i in range(3)]


if __name__ == '__main__':
    paths = load(sys.argv[1] if len(sys.argv) > 1 else 'reel_2026-12-02.log')
    still = [[(t, 0.5) for t, _ in paths[-1]]]
    for lat in (0.08, 0.10, 0.12):
        print(f"--- true delay {lat * 1000:.0f} ms")
        for name, c in [("bang-bang (live values)", BangBang()),
                        ("pulse", Pulse())]:
            i, e, s = score(paths, c, lat); i2, e2, s2 = score(still, c, lat)
            print(f"{name:26s} real fish: inside={i:.0%} |err|={e:.4f} sw/s={s:4.1f}   still fish: |err|={e2:.4f} sw/s={s2:4.1f}")

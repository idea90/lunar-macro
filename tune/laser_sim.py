"""Blade Of Glorp laser: which parking rule keeps the fish inside the SHRUNK bar through the strike?

The strike shrinks the bar to ~1/3 of its width around its centre for ~0.3 s (Fisch "Control" = bar size;
video tune/glorp/glorp_laser.mp4, 2026-12-04). So the bar centre must be within ~0.34*W/2 of the fish.
Replays the logged fish paths from warning start to strike + 0.3 s against the reel_sim bar model.
    python3 laser_sim.py glorp/glorp_laser.log
"""
import re, sys, random, statistics as st
import reel_sim as rs
from reel_sim import Pulse, DT

OFFSET = 19 * 3600 + 41 * 60 + 13.438          # log time -> video time for glorp_laser
BEAMS = [11.11, 16.96, 26.96, 41.05, 44.92, 48.81, 58.46]   # video time (44.92 predicted)
SHRINK = 0.34


def load(log):
    rows = []
    for l in open(log, errors='ignore'):
        m = re.search(r'(\d\d):(\d\d):(\d\d\.\d+) D/FischReel.*fish=([\d.]+) .*bar=([\d.]+) w=([\d.]+) vel=(-?[\d.]+)', l)
        if m: rows.append((int(m[1]) * 3600 + int(m[2]) * 60 + float(m[3]) - OFFSET, float(m[4]), float(m[5]), float(m[6]), float(m[7])))
    return rows


class Park(Pulse):
    """Pulse, but from warning start: aim at the fish predicted `lead` s ahead, with damping kd*kdMul."""
    def __init__(s, kdMul=1.0, kpMul=1.0, lead=0.0, band=0.25, **kw):
        super().__init__(**kw); s.kdMul, s.kpMul, s.lead, s.band = kdMul, kpMul, lead, band
    def reset(s):
        super().reset(); s.fprev = None; s.fv = 0.0
    def step(s, fish, bar, now):
        if s.fprev is not None: s.fv += 0.3 * ((fish - s.fprev) / DT - s.fv)
        s.fprev = fish
        kp, kd, far = s.kp, s.kd, s.far
        s.kp, s.kd, s.far = kp * s.kpMul, kd * s.kdMul, s.band
        out = super().step(fish + s.fv * s.lead, bar, now)
        s.kp, s.kd, s.far = kp, kd, far
        return out


def trial(rows, beam, ctl, seed, lat=0.10):
    R = [r for r in rows if beam - 1.35 <= r[0] <= beam + 0.3]
    if len(R) < 20: return None
    W = st.median(r[3] for r in R[:10])
    rs.W = W
    rnd = random.Random(seed); ctl.reset()
    pos, vel = R[0][2], R[0][4]; hist = []
    t, i, worst = R[0][0], 0, 0.0
    while t < beam + 0.3:
        while i < len(R) - 1 and R[i + 1][0] <= t: i += 1
        fish = R[i][1]
        hold = ctl.step(fish, round(pos * 2424 + rnd.gauss(0, 0.7)) / 2424, t)
        hist.append((t, hold)); hist = hist[-40:]
        applied = next((h for tt, h in reversed(hist) if tt <= t - lat), False)
        vel += (rs.A_HOLD if applied else -rs.A_REL) * DT; pos += vel * DT
        if t >= beam: worst = max(worst, abs(fish - pos) - SHRINK * W / 2)
        t += DT
    return worst   # <= 0: fish stayed in the shrunk bar the whole strike


if __name__ == '__main__':
    rows = load(sys.argv[1] if len(sys.argv) > 1 else 'glorp/glorp_laser.log')
    variants = [("pulse (no park)", lambda: Park()),
                ("live park kd*3 band .5", lambda: Park(kdMul=3, band=0.5)),
                ("kd*1.5 band .5", lambda: Park(kdMul=1.5, band=0.5)),
                ("kp*2 kd*2 band .5", lambda: Park(kpMul=2, kdMul=2, band=0.5)),
                ("lead .15 kd*1.5 band .5", lambda: Park(kdMul=1.5, band=0.5, lead=0.15)),
                ("lead .15 kp*2 kd*2 band .5", lambda: Park(kpMul=2, kdMul=2, band=0.5, lead=0.15)),
                ("lead .3 kp*2 kd*2 band .5", lambda: Park(kpMul=2, kdMul=2, band=0.5, lead=0.3))]
    for name, mk in variants:
        res = [trial(rows, b, mk(), s) for b in BEAMS for s in range(6)]
        res = [r for r in res if r is not None]
        ok = sum(r <= 0 for r in res)
        print(f"{name:28s} kept in shrunk bar: {ok}/{len(res)}  mean worst miss {st.mean(max(r, 0) for r in res):.4f}")

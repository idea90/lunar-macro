# Gesture lab: the stuck-touch bug (2026-12-02)

`GestureLabActivity` (android/.../GestureLab.kt, debug builds only) logs every touch it gets and runs
gesture patterns through the accessibility service. `run.sh P1 P2 ...` runs patterns and saves each
one's touch log (`P*.log`) and Android's touch state (`P*.touch`, from `dumpsys input`).

## Findings
| Pattern | What | Result |
|---|---|---|
| P1 | one tap | clean |
| P2 | 1-finger hold cut off by a tap | clean (app gets CANCEL) |
| P5 | reel pulses: 1-finger hold cancelled by 1 ms tap, x20 | clean |
| P3 | **2-finger hold cut off** by a tap | **STUCK**: 2 pointers stay down system-wide; no CANCEL delivered; every later accessibility touch swallowed |
| P8 | **3-finger hold cut off** | **STUCK** (3 pointers): the 2026-12-01 incident |
| P4 | 3-finger taps every 10 ms | clean: they were cancelled before any finger went down |
| P6 | 2-finger hold, re-sent with one finger toggled | **STUCK** on the first change |
| P7 | continuation that just leaves a finger out | **STUCK** (that's a cancel) |
| P9 | continuation: finger lifts via an ending segment | lift clean; adding a finger in a continuation is refused (1-finger cancel, clean) |
| P10 | lift = ending continuation, press = fresh gesture only when <=1 finger down | clean, all transitions |
| P11 | `TwoFingerHold`, random changes every 30-90 ms for 8 s (x3) | clean |

**Rule:** never cancel/replace a gesture while 2+ of its fingers are down.

**Recovery without a restart:** a normal tap with at least as many fingers as are stuck (R1 = 2 fingers,
R4 = 3 fingers) clears it. The recovery tap itself is not delivered to any app. A 2-finger tap does
NOT clear 3 stuck fingers. Reinstalling the app or pressing Home does not clear it either.

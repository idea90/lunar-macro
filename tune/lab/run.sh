#!/bin/sh
# Run gesture-lab patterns on the phone and record what happened.  usage: run.sh P1 P2 ...
cd "$(dirname "$0")"
for exp in "$@"; do
  adb logcat -c
  adb shell am start -n dev.fischmacro/.GestureLabActivity --es exp "$exp" >/dev/null
  case "$exp" in P5|P6|P10) w=7;; P11) w=12;; S2) w=8;; *) w=5;; esac
  sleep $w
  adb logcat -d -s FischLab:* > "$exp.log"
  adb shell dumpsys input | sed -n '/TouchStatesByDisplay/,/CursorStatesByDisplay/p' > "$exp.touch"
  echo "== $exp: $(grep -c . "$exp.log") log lines; touch state: $(head -1 "$exp.touch" | sed 's/ *TouchStatesByDisplay: *//')"
  grep -E "pointersStillDown|still thinks|CANCELLED|CANCEL |done" "$exp.log" | sed 's/.*FischLab([0-9 ]*): //' | tail -6
  grep -E "touchingPointers" "$exp.touch" | head -3
done

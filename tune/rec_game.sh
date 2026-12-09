#!/bin/bash
# Full-res phone recording that only keeps footage of Roblox.
# Waits until Roblox is on screen, records up to 90 s clips; if another app comes to the front mid-clip,
# that clip is stopped and deleted (it may show private apps). Usage: tune/rec_game.sh <out_dir> <name> [clips=2] [max_wait_s=600]
out=${1:?out dir}; name=${2:?name}; want=${3:-2}; maxwait=${4:-600}
mkdir -p "$out"
fg() { adb shell dumpsys activity activities | grep -m1 topResumedActivity | grep -q com.roblox.client; }
got=0; start=$(date +%s)
while [ "$got" -lt "$want" ]; do
    if [ $(( $(date +%s) - start )) -gt "$maxwait" ]; then echo "gave up waiting for Roblox after ${maxwait}s ($got clips)"; break; fi
    if ! fg; then sleep 2; continue; fi
    i=$((got + 1)); f=/sdcard/Download/${name}$i.mp4
    echo "$(date +%T) recording clip $i"
    adb shell screenrecord --size 2424x1080 --bit-rate 20000000 --time-limit 90 "$f" &
    rec=$!; clean=1
    while kill -0 $rec 2>/dev/null; do
        sleep 2
        if kill -0 $rec 2>/dev/null && ! fg; then clean=0; adb shell pkill -INT screenrecord; break; fi
    done
    wait $rec 2>/dev/null
    if [ $clean = 1 ]; then
        adb pull -q "$f" "$out/" && adb shell rm "$f" && got=$i && echo "$(date +%T) kept $out/${name}$i.mp4"
    else
        sleep 1; adb shell rm -f "$f"; echo "$(date +%T) Roblox left the screen: clip deleted, waiting again"
    fi
done
echo "done: $got clip(s)"

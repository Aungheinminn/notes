#!/usr/bin/env bash
# Temporary: types on the emulator's on-screen keyboard in each kind of field and screenshots each step.
set -u
OUT=repro-out
mkdir -p "$OUT"
step=0
shot() { step=$((step+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $step)-$1.png"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/$(printf %02d $step)-$1.xml" >/dev/null 2>&1; }
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
  local xy
  xy=$(python3 - "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
want = sys.argv[1]
for n in ET.parse("ui.xml").iter("node"):
    if n.get("text") == want or n.get("content-desc") == want:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
  echo "tap '$1' -> $xy"
  [ -n "$xy" ] && adb shell input tap $xy
  sleep 1.5
}
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global window_animation_scale 0
adb shell wm size > "$OUT/screen.txt"
adb shell wm density >> "$OUT/screen.txt"
adb shell am start -n com.aungheinmin.notes/.MainActivity
sleep 6
shot home

declare -A K=([q]="16 467" [w]="48 467" [e]="80 467" [r]="112 467" [t]="144 467" [y]="176 467" [u]="208 467" [i]="240 467" [o]="272 467" [p]="304 467" [a]="32 517" [s]="64 517" [d]="96 517" [f]="128 517" [g]="160 517" [h]="192 517" [j]="224 517" [k]="256 517" [l]="288 517" [z]="64 566" [x]="96 566" [c]="128 566" [v]="160 566" [b]="192 566" [n]="224 566" [m]="256 566" [_]="175 612" [BS]="293 566")
typ() { for c in "$@"; do adb shell input tap ${K[$c]}; sleep 0.35; done; }
run() {
  local name=$1
  adb shell dumpsys input_method | grep -E "mCurMethodId|mInputShown" > "$OUT/ime-$name.txt"
  shot "$name-focused"
  typ h e l l o _ w o r l d; sleep 1; shot "$name-hello-world"
  typ BS BS BS; sleep 1; shot "$name-bs3"
  typ a b c; sleep 1; shot "$name-abc"
  typ BS BS BS BS BS BS BS BS BS BS BS BS BS BS BS BS; sleep 1; shot "$name-bs-all"
  typ x y z; sleep 1; shot "$name-xyz"
  adb shell input swipe 293 566 293 566 3000; sleep 1; shot "$name-hold-bs"
  typ m o r e; sleep 1; shot "$name-more"
}

tap_text "New Folder"; sleep 2; run folder
adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 1.5; shot back-home

tap_text "New Note"; sleep 3; run editor
adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 1.5

tap_text "Search"; sleep 3; run search

adb logcat -d > "$OUT/logcat.txt"

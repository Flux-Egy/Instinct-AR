#!/usr/bin/env bash
# Runs on the CI emulator: proves the window system with taps, and captures what each tap did.
# Every window coordinate below is in the reference frame's pixel space (576 x 1024), which is the
# device size capture-scenes.sh sets, so one unit is one pixel and the numbers match the painter.
set -uo pipefail
mkdir -p screenshots logs

launch() {
  adb logcat -c || true
  adb shell am force-stop ar.instinct.ar
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene "$1" > "logs/windows-launch-$1.txt" 2>&1 || true
  sleep 6
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
}
shot() { adb exec-out screencap -p > "screenshots/$1.png" || true; }
logs() { adb logcat -d -s InstinctAR InstinctTouch > "logs/$1.txt" 2>&1 || true; }
stop() { adb shell am force-stop ar.instinct.ar; }

# A tap whose coordinates were not read is a tap that silently does nothing, and a screenshot of an
# unchanged scene then reads as a pass. The first attempt at the strip step did exactly that: the sed
# that pulled the tab out of the log held raw control bytes instead of backreferences, so every tap
# below was issued with no numbers at all and the step still finished green. Coordinates are checked
# here, and a missing pair fails the step.
tapxy() {
  case "${1:-}" in
    [0-9]*,[0-9]*) ;;
    *) echo "no tap coordinates were read from the log (got '${1:-}')" >&2; exit 1 ;;
  esac
  adb shell input tap "${1%,*}" "${1#*,}" || true
}

# Window geometry, as MainActivity opens it (measured shapes: wide 500 x 285, phone 290 x 500):
#   browser  500 x 285 at (288, 600)  -> frame x  38..538, y 457..742
#   clip     296 x 232 at (150, 200)  -> frame x   2..298, y  84..316
# Dark chrome draws the pill above a window; light chrome draws it below and puts a title bar on top.

echo "== a window hosting a real page =="
launch windows
shot windows-one
logs windows-one
stop

echo "== two windows: bring the one behind forward, then drag the one in front =="
launch windows-two
shot windows-two
logs windows-two-before
# A tap on the clip window's own frame, clear of its content, brings it forward.
adb shell input tap 250 310 || true
sleep 2
shot windows-two-raised
logs windows-two-raised
stop

launch windows-two
# Drag the browser by the handle bar inside its bottom edge: from (288, 735) up and left.
adb shell input swipe 288 735 208 600 400 || true
sleep 2
shot windows-two-dragged
logs windows-two-dragged
stop

echo "== the floating pill drives the focused window: pause the clip, then close the page =="
launch windows-two
# Clip pill sits above the clip at y 58; the pause glyph is the second of six, at x 102.
adb shell input tap 102 58 || true
sleep 2
shot windows-two-paused
logs windows-two-paused
stop

launch windows-two
# Browser pill sits above the browser at y 431; the red X is the last of four, at x 336.
adb shell input tap 336 431 || true
sleep 2
shot windows-two-closed
logs windows-two-closed
stop

echo "== the interface opens a window: the action pill =="
# Every tile on the emulator is a device app, and a device app launches itself instead of opening a
# window of ours, so the reachable entry point here is the action pill: three 132-wide pills with
# 12 gaps, centred at y 570, so the third (فتح لوحة) is centred at (420, 570).
launch launcher
shot windows-launcher
adb shell input tap 420 570 || true
sleep 6
shot pill-opened-window
logs pill-opened-window
stop

echo "== the same windows in the light title-bar chrome =="
launch windows-light
shot windows-light
logs windows-light-before
# The clip's title bar sits at y 84..114: a tap there brings the clip to the front.
adb shell input tap 150 100 || true
sleep 2
shot windows-light-raised
logs windows-light-raised
stop

launch windows-light
# The window buttons are at the trailing end of the title bar: close is centred at (520, 472).
adb shell input tap 520 472 || true
sleep 2
shot windows-light-closed
logs windows-light-closed
stop

echo "== the browser window's tab strip and address bar =="
# The taps below use the coordinates the app itself logged, not numbers copied from a comment: a tab
# that moved would otherwise be a tap that quietly missed, which is exactly what happened on the
# first attempt at this step.
launch windows-light
shot strip-before
logs strip-before
strip=$(grep -o "strip win-browser tabs .*" logs/strip-before.txt | tail -1)
tab2=$(echo "$strip" | sed -E 's/.*[ ]1:([0-9]+),([0-9]+).*/\1,\2/')
plus=$(echo "$strip" | sed -E 's/.*plus ([0-9]+),([0-9]+).*/\1,\2/')
echo "strip before: $strip" > logs/strip-coords.txt
echo "tab2=$tab2 plus=$plus" >> logs/strip-coords.txt
tapxy "$tab2"
sleep 5
shot strip-second-tab
logs strip-second-tab
# The tap has to show up as the action it means, not just as a different picture: the second tab is
# index 1, and the dispatch line is what proves the finger landed on it.
grep -q "window tab 1 on win-browser" logs/strip-second-tab.txt || {
  echo "the second tab did not answer: no tab dispatch in logs/strip-second-tab.txt" >&2; exit 1; }
strip2=$(grep -o "strip win-browser tabs .*" logs/strip-second-tab.txt | tail -1)
plus2=$(echo "$strip2" | sed -E 's/.*plus ([0-9]+),([0-9]+).*/\1,\2/')
echo "strip after the second tab: $strip2" >> logs/strip-coords.txt
tapxy "$plus2"
sleep 4
shot strip-new-tab
logs strip-new-tab
grep -q "window tab -1 on win-browser" logs/strip-new-tab.txt || {
  echo "the new-tab control did not answer: no dispatch in logs/strip-new-tab.txt" >&2; exit 1; }
strip3=$(grep -o "strip win-browser tabs .*" logs/strip-new-tab.txt | tail -1)
cross3=$(echo "$strip3" | sed -E 's/.*cross ([0-9]+),([0-9]+).*/\1,\2/')
echo "strip after the plus: $strip3" >> logs/strip-coords.txt
tapxy "$cross3"
sleep 3
shot strip-tab-closed
logs strip-tab-closed
grep -q "window tab close .* on win-browser" logs/strip-tab-closed.txt || {
  echo "the tab cross did not answer: no close dispatch in logs/strip-tab-closed.txt" >&2; exit 1; }
echo "strip after the close: $(grep -o 'strip win-browser tabs .*' logs/strip-tab-closed.txt | tail -1)" >> logs/strip-coords.txt
adb logcat -d -b crash > logs/crash-strips.txt 2>&1 || true
stop

echo "== the media window's control bar =="
launch windows-light
shot controlbar-before
logs controlbar-before
ctl=$(grep -o "control win-clip glyphs .*" logs/controlbar-before.txt | tail -1)
play=$(echo "$ctl" | awk '{for(i=1;i<=NF;i++) if($i=="glyphs") print $(i+2)}')
mute=$(echo "$ctl" | awk '{for(i=1;i<=NF;i++) if($i=="glyphs") print $(i+4)}')
echo "control bar: $ctl" > logs/controlbar-coords.txt
echo "play=$play mute=$mute" >> logs/controlbar-coords.txt
tapxy "$play"
sleep 3
shot controlbar-paused
adb logcat -d -s InstinctAR InstinctTouch InstinctVideo > logs/controlbar-paused.txt 2>&1 || true
grep -q "window control PAUSE on win-clip" logs/controlbar-paused.txt || {
  echo "the pause control did not answer: no control dispatch in logs/controlbar-paused.txt" >&2; exit 1; }
tapxy "$mute"
sleep 2
shot controlbar-muted
adb logcat -d -s InstinctAR InstinctTouch InstinctVideo > logs/controlbar-muted.txt 2>&1 || true
grep -q "window control VOLUME on win-clip" logs/controlbar-muted.txt || {
  echo "the mute control did not answer: no control dispatch in logs/controlbar-muted.txt" >&2; exit 1; }
adb logcat -d -b crash > logs/crash-controlbar.txt 2>&1 || true
stop

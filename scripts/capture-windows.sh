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

# Window geometry, as MainActivity opens it (measured shapes: wide 500 x 285, phone 290 x 500):
#   browser  500 x 285 at (288, 560)  -> frame x  38..538, y 417..702
#   clip     296 x 232 at (168, 230)  -> frame x  20..316, y 114..346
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
adb shell input tap 300 340 || true
sleep 2
shot windows-two-raised
logs windows-two-raised
stop

launch windows-two
# Drag the browser by the handle bar inside its bottom edge: from (288, 695) up and left.
adb shell input swipe 288 695 208 560 400 || true
sleep 2
shot windows-two-dragged
logs windows-two-dragged
stop

echo "== the floating pill drives the focused window: pause the clip, then close the page =="
launch windows-two
# Clip pill sits above the clip at y 88; the pause glyph is the second of six, at x 120.
adb shell input tap 120 88 || true
sleep 2
shot windows-two-paused
logs windows-two-paused
stop

launch windows-two
# Browser pill sits above the browser at y 391; the red X is the last of four, at x 336.
adb shell input tap 336 391 || true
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
# The clip's title bar sits at y 114..144: a tap there brings the clip to the front.
adb shell input tap 168 130 || true
sleep 2
shot windows-light-raised
logs windows-light-raised
stop

launch windows-light
# The window buttons are at the trailing end of the title bar: close is centred at (520, 432).
adb shell input tap 520 432 || true
sleep 2
shot windows-light-closed
logs windows-light-closed
stop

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

# Window geometry, as MainActivity opens it:
#   browser  460 x 300 at (330, 580)  -> frame x 100..560, y 430..730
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
# Drag the browser by the handle bar inside its bottom edge: from (330, 725) up and left.
adb shell input swipe 330 725 250 600 400 || true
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
# Browser pill sits above the browser at y 404; the red X is the last of four, at x 378.
adb shell input tap 378 404 || true
sleep 2
shot windows-two-closed
logs windows-two-closed
stop

echo "== a launcher tile opens a window: the one path through the interface =="
# The picker step earlier in the session pins a real app into the launcher, which moves every tile.
# Clearing the app's data puts the built-in catalogue back, so these tile coordinates are the ones
# the painter draws.
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
launch launcher
shot windows-launcher
# Launcher row two is centred at y 470 with a pitch of 88: the browser tile is the second of four,
# at (244, 470). A tap there has to put a window in the room, not the old panel.
adb shell input tap 244 470 || true
sleep 6
shot tile-opened-window
logs tile-opened-window
stop

echo "== a second tile opens a second window that can be raised and dragged =="
launch launcher
adb shell input tap 244 470 || true
sleep 5
adb shell input tap 464 370 || true
sleep 6
shot tile-two-windows
logs tile-two-windows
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
# The window buttons are at the trailing end of the title bar: close is centred at (542, 445).
adb shell input tap 542 445 || true
sleep 2
shot windows-light-closed
logs windows-light-closed
stop

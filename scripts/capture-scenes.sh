#!/usr/bin/env bash
# Runs on the CI emulator: launches the app, records logcat and any crash, then captures one
# screenshot per scene. Kept in a file because the emulator action executes each line of its inline
# script in a separate shell, which breaks multi-line loops.
set -uo pipefail

# Every input and every capture is checked: see scripts/capture-lib.sh.
source "$(dirname "$0")/capture-lib.sh"

mkdir -p screenshots logs
adb install -r apk/*.apk || exit 1
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb shell wm size 576x1024
adb shell wm density 160
# Android shows a one-time "Viewing full screen" card over immersive apps; it eats the first tap.
adb shell settings put secure immersive_mode_confirmations confirmed || true
# System dialogs (including an emulator ANR card) must not sit over a capture.
adb shell settings put global anr_show_background 0 || true

echo "== plain launch, logcat capture =="
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch.txt 2>&1
sleep 8
echo "pid: $(adb shell pidof ar.instinct.ar || echo none)" | tee logs/pid.txt
adb logcat -d -b crash > logs/crash.txt 2>&1 || true
adb logcat -d > logs/logcat.txt 2>&1 || true
shot 00-launch
adb shell am force-stop ar.instinct.ar

for scene in launcher launcher-palm launcher-page2 panels dwell hand web env hud vr webpanel addapps; do
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene "$scene" > "logs/launch-$scene.txt" 2>&1 || true
  sleep 6
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
  shot "$scene"
  adb logcat -d -b crash > "logs/crash-$scene.txt" 2>&1 || true
  adb shell am force-stop ar.instinct.ar
done

echo "== the action pill opens a window with a real page =="
adb logcat -c || true
adb shell am force-stop ar.instinct.ar
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-tap.txt 2>&1 || true
sleep 8
# This step used to tap (488, 224) and call it the browser tile. That point is empty space, and on this
# build the launcher's tiles are the device's own apps, so there is no browser tile to tap at all.
# What opens a real page in a window is the third action pill, فتح لوحة, at (420, 570), and the step
# now says that and requires the window it opens.
adb logcat -d -s InstinctAR InstinctTouch | grep "launcher tiles" | tail -1 > logs/launcher-tiles.txt
need_nonempty logs/launcher-tiles.txt "launcher-tiles"
tap 420 570
sleep 2
shot webpanel-tap-early
sleep 7
shot webpanel-tap
adb logcat -d -s InstinctAR InstinctWeb > logs/webpanel-tap.txt 2>&1 || true
need logs/webpanel-tap.txt "window open" "the action pill did not open a window"
adb logcat -d -b crash > logs/crash-tap.txt 2>&1 || true
adb logcat -d > logs/logcat-tap.txt 2>&1 || true
# Swipe to the next launcher page. The window opened above is closed first, so this swipe starts on
# the launcher rather than on a page: without that the swipe proved nothing about paging.
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-swipe.txt 2>&1 || true
sleep 8
swipe_free 430 370 140 370 300
sleep 2
shot launcher-swipe
adb logcat -d -s InstinctAR InstinctTouch > logs/launcher-swipe.txt 2>&1 || true
need logs/launcher-swipe.txt "page=1" "the swipe did not turn the launcher to the next page"
adb shell am force-stop ar.instinct.ar

# Environment menu, then select the first slot.
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-env-menu.txt 2>&1 || true
sleep 4
tap 288 258
sleep 2
shot env-menu
tap 47 420
sleep 5
shot env-selected
adb logcat -d -b crash > logs/crash-env-menu.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window comes back where it was, in the same room, after the process is killed =="
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
# A fixed head angle of zero, so the rectangle the painter draws and the rectangle the model holds are
# the same numbers: the comparison below is an exact string match on purpose.
adb shell am start -W -n ar.instinct.ar/.MainActivity --es yaw 0 > logs/launch-restore-first.txt 2>&1 || true
sleep 8
# A room first, because the window has to come back with the room it stood in.
tap 288 258
sleep 2
tap 47 420
sleep 5
adb logcat -d -s InstinctAR | grep "environment selected" | tail -1 > logs/restore-room.txt 2>&1 || true
need_nonempty logs/restore-room.txt "restore-room"
# Then a window, opened from the action pill and moved by the handle inside its bottom edge, which is
# where the dark chrome puts the drag strip (the light chrome puts it in the title bar). The drag is
# straight up: a 500 wide window on a 576 wide frame can only be centred between x 250 and x 326, so a
# sideways drag is clamped back on screen and the saved rectangle would not be the one that was asked
# for.
tap 420 570
sleep 6
adb logcat -d -s InstinctAR InstinctTouch | grep "window open" > logs/restore-open.txt 2>&1 || true
need logs/restore-open.txt "window open" "the action pill opened no window to move"
swipe 288 735 288 660 400
sleep 2
shot restore-moved
# The saved rectangle, not the drag-end rectangle: the drag end line is the painted box, which a leaned
# window widens by the projection, and it cannot be compared with a restored model rectangle.
adb logcat -d -s InstinctAR | grep "arrangement save" | tail -1 > logs/restore-moved.txt 2>&1 || true
need_nonempty logs/restore-moved.txt "restore-moved"
moved_rect=$(grep -o "rect=window [a-z-]* [-0-9]*,[0-9-]*,[0-9-]*,[0-9-]*" logs/restore-moved.txt | sed "s/rect=//" | tail -1)
: > logs/restore-compare.txt
echo "settled:  ${moved_rect:-none}" >> logs/restore-compare.txt
# A real kill, not a scene reload: the process has to be gone before the second launch, and the run
# says so rather than assuming it.
adb shell am force-stop ar.instinct.ar
sleep 2
adb shell pidof ar.instinct.ar > logs/restore-pid.txt 2>&1 || true
need_empty logs/restore-pid.txt "restore-pid"
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es yaw 0 > logs/launch-restore-second.txt 2>&1 || true
sleep 9
shot restore-after
adb logcat -d -s InstinctAR | grep -E "window restore|arrangement restored" > logs/restore-after.txt 2>&1 || true
need_nonempty logs/restore-after.txt "restore-after"
need logs/restore-after.txt "arrangement restored windows=1" "the arrangement was not restored after the process was killed"
restored_rect=$(grep -o "rect=window [a-z-]* [-0-9]*,[0-9-]*,[0-9-]*,[0-9-]*" logs/restore-after.txt | sed "s/rect=//" | tail -1)
echo "restored: ${restored_rect:-none}" >> logs/restore-compare.txt
if [ -z "$moved_rect" ] || [ "$moved_rect" != "$restored_rect" ]; then
  echo "the window did not come back where it was: settled '${moved_rect:-none}', restored '${restored_rect:-none}'" >&2
  exit 1
fi
need logs/restore-after.txt "room=beach" "the window came back in a different room"
echo "the window came back at ${restored_rect}, in the same room, after the process was killed"
adb logcat -d -b crash > logs/crash-restore.txt 2>&1 || true
# The saved workspace is what this step proved; the steps after it want a known screen, so it goes.
clear_arrangement

# Persistence: add the first app in the picker, force stop, relaunch, and read the stored list.
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene addapps > logs/launch-addapps.txt 2>&1 || true
sleep 5
tap_raw 288 200
sleep 2
adb shell run-as ar.instinct.ar cat /data/data/ar.instinct.ar/shared_prefs/instinct_ar_launcher.xml > logs/prefs-before-restart.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
sleep 1
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-after-restart.txt 2>&1 || true
sleep 4
shot launcher-after-restart
adb shell run-as ar.instinct.ar cat /data/data/ar.instinct.ar/shared_prefs/instinct_ar_launcher.xml > logs/prefs-after-restart.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

# Move and resize the panel. Each drag gets its own fresh launch, because a drag changes the panel
# geometry and the next drag's coordinates depend on it.
# Panel: 520x330 centred at (288, 430), so the handle sits at (288, 589) and the bracket at (548, 595).
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-drag.txt 2>&1 || true
sleep 6
shot panel-before-drag
adb logcat -d -s InstinctAR | grep "panel content" > logs/content.txt 2>&1 || true
need_nonempty logs/content.txt "content"
adb logcat -d -s InstinctWeb > logs/webview.txt 2>&1 || true
adb shell dumpsys activity top > logs/hierarchy.txt 2>&1 || true
swipe 288 589 288 500 300
sleep 2
echo "pid after move: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
shot panel-moved
adb logcat -d -s InstinctTouch > logs/touch-move.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-move.txt 2>&1 || true
adb logcat -d > logs/logcat-move.txt 2>&1 || true

adb shell am force-stop ar.instinct.ar
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-resize.txt 2>&1 || true
sleep 6
swipe 548 595 470 530 600
sleep 2
echo "pid after resize: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
shot panel-resized
adb logcat -d -s InstinctTouch > logs/touch-resize.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep "panel content" > logs/content-resized.txt 2>&1 || true
need_nonempty logs/content-resized.txt "content-resized"
adb logcat -d -b crash > logs/crash-resize.txt 2>&1 || true
adb logcat -d > logs/logcat-resize.txt 2>&1 || true

# Close the panel from its control pill (last glyph, x 352, y 241) and prove it closed.
tap 352 241
sleep 3
shot webpanel-closed
adb logcat -d -b crash > logs/crash-close.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

for envslot in beach night-forest snow desert lounge stars lake dark-room day-forest; do
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher --es env "$envslot" > "logs/launch-env-$envslot.txt" 2>&1 || true
  sleep 3
  shot "env-$envslot"
  adb shell am force-stop ar.instinct.ar
done

echo "== crash buffers =="
cat logs/crash.txt || true
echo "== environment menu closes on a tap away from the slots =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-env-dismiss.txt 2>&1 || true
sleep 6
tap 288 258
sleep 2
shot env-menu-open
tap 500 900
sleep 2
shot env-menu-dismissed
adb logcat -d -s InstinctTouch | grep -E "env menu dismissed" > logs/env-dismiss.txt 2>&1 || true
need_nonempty logs/env-dismiss.txt "env-dismiss"
adb logcat -d -b crash > logs/crash-env-dismiss.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the page arrow turns to the next page =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-page-arrow.txt 2>&1 || true
sleep 6
shot page-arrow-before
# The arrow sits at (520, 570), past the three action pills.
tap 520 570
sleep 2
shot page-arrow-after
adb logcat -d -s InstinctTouch | grep "page arrow" > logs/page-arrow.txt 2>&1 || true
need_nonempty logs/page-arrow.txt "page-arrow"
adb logcat -d -b crash > logs/crash-page-arrow.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== pick an app from the picker =="
adb shell am force-stop ar.instinct.ar
# Start from a clean list so the pick in this step is the only one that can be in the capture.
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene addapps > logs/launch-picker.txt 2>&1 || true
sleep 7
shot picker-before
# Rows in the picker are 139 tall from y 70; the third row, Camera, is centred at y 275.
tap_raw 300 275
sleep 2
# إغلاق sits at the bottom right of the dialog.
tap_raw 460 985
sleep 2
shot picker-picked
adb logcat -d -s InstinctAR | grep -E "picker " > logs/picker.txt 2>&1 || true
need_nonempty logs/picker.txt "picker"
adb logcat -d -b crash > logs/crash-picker.txt 2>&1 || true
adb logcat -d > logs/logcat-picker.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the خروج pill leaves the interface =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-exit.txt 2>&1 || true
sleep 6
# Three action pills: خروج spans x 78..210 at y 570, so its centre is (144, 570).
tap 144 570
sleep 3
shot exit-pill
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -4 > logs/after-exit.txt 2>&1 || true
need_nonempty logs/after-exit.txt "after-exit"
adb logcat -d -b crash > logs/crash-exit.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== back closes the panel before leaving the app =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-back.txt 2>&1 || true
sleep 7
key 4
sleep 2
shot back-closes-panel
echo "pid after back: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb logcat -d -s InstinctAR | grep "back closes" > logs/back.txt 2>&1 || true
need_nonempty logs/back.txt "back"
adb logcat -d -b crash > logs/crash-back.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== tapping a tile opens the real app =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-tile.txt 2>&1 || true
sleep 6
# First tile slot: five tiles per row, the first centred at (116, 372).
tap 116 372
sleep 4
shot tile-launched
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -4 > logs/after-tile-tap.txt 2>&1 || true
need_nonempty logs/after-tile-tap.txt "after-tile-tap"
adb logcat -d -b crash > logs/crash-tile.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== palm button opens and closes the launcher =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-palm.txt 2>&1 || true
sleep 6
shot palm-open
# The palm button sits at (150, 690) with a 34 wide circle.
tap 150 690
sleep 2
shot palm-closed
tap 150 690
sleep 2
shot palm-reopened
adb logcat -d -s InstinctTouch | grep "palm tap" > logs/palm-actions.txt 2>&1 || true
need_nonempty logs/palm-actions.txt "palm-actions"
adb logcat -d -b crash > logs/crash-palm.txt 2>&1 || true
adb logcat -d > logs/logcat-palm.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== video panel: plays, pauses, closes =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene videopanel > logs/launch-videopanel.txt 2>&1 || true
sleep 7
shot videopanel
adb logcat -d -s InstinctVideo > logs/video.txt 2>&1 || true
# The media pill sits above a 480x300 panel centred at (288, 430): centre y 256, seven glyphs from
# x 199.5 with a pitch of 29.5. Glyph 1 is play/pause, glyph 6 is the red close.
tap 229 256
sleep 2
shot videopanel-paused
# The video pill has seven glyphs from x 199.5 with a 29.5 pitch: 0 rewind, 2 forward,
# 3 volume, 4 expand, 5 collapse, 6 close. Expanding moves the panel, and the pill goes with it, so
# collapse and close are tapped where the expanded panel puts the pill (y 86, not y 256).
tap 200 256
sleep 1
tap 258 256
sleep 1
tap 288 256
sleep 1
tap 318 256
sleep 2
shot videopanel-expanded
tap 347 86
sleep 2
shot videopanel-collapsed
# Dragging the media bar scrubs the clip: the bar runs from x 188 to 388 at y 592.
swipe 200 592 380 592 400
sleep 2
shot videopanel-scrubbed
adb logcat -d -s InstinctAR | grep "scrub to" > logs/video-scrub.txt 2>&1 || true
need_nonempty logs/video-scrub.txt "video-scrub"
tap 376 256
sleep 2
shot videopanel-closed
adb logcat -d -s InstinctAR | grep "panel action" > logs/video-actions.txt 2>&1 || true
need_nonempty logs/video-actions.txt "video-actions"
adb logcat -d -b crash > logs/crash-videopanel.txt 2>&1 || true
adb logcat -d > logs/logcat-videopanel.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the web pill: back, then reload and expand =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-webpill.txt 2>&1 || true
sleep 7
# Four glyphs from x 199.5 with a 59 pitch at y 241: back, reload, expand, close. A fresh page has
# no history, so back closes the panel.
tap 200 241
sleep 2
shot webpill-back
adb shell am force-stop ar.instinct.ar
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel >> logs/launch-webpill.txt 2>&1 || true
sleep 7
tap 258 241
sleep 3
shot webpill-reloaded
tap 318 241
sleep 2
shot webpill-expanded
# The expanded panel puts the pill at y 86; close is the fourth glyph.
tap 376 86
sleep 2
shot webpill-closed
adb logcat -d -s InstinctAR | grep "panel action" > logs/webpill.txt 2>&1 || true
need_nonempty logs/webpill.txt "webpill"
adb logcat -d -b crash > logs/crash-webpill.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== camera refused: the app says so and keeps drawing =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
# Mark the permission as refused and fixed, which is what a user gets after refusing twice: the
# system stops asking and answers the request with a denial, so the app reaches its own notice.
adb shell pm revoke ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb shell cmd package set-permission-flags ar.instinct.ar android.permission.CAMERA user-set user-fixed 2>/dev/null || true
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-nocamera.txt 2>&1 || true
sleep 7
shot no-camera
echo "pid without camera: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb logcat -d -s InstinctAR | grep -E "camera notice|camera unavailable|camera permission" > logs/no-camera.txt 2>&1 || true
need_nonempty logs/no-camera.txt "no-camera"
adb logcat -d -b crash > logs/crash-nocamera.txt 2>&1 || true
adb shell cmd package clear-permission-flags ar.instinct.ar android.permission.CAMERA user-set user-fixed 2>/dev/null || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb shell am force-stop ar.instinct.ar

echo "== open and close a panel six times =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-repeat.txt 2>&1 || true
sleep 6
for round in 1 2 3 4 5 6; do
  # فتح لوحة opens a window with a page in it, and that window's pill sits above it at y 431 with the
  # red X last of four at x 336. The panel path's close at (376, 241) belongs to a pill that no longer
  # exists in this flow, and tapping it opened and closed nothing.
  tap 420 570
  sleep 3
  tap 336 431
  sleep 2
done
shot panel-repeat
adb logcat -d -s InstinctAR > logs/repeat-counts.txt 2>&1 || true
opens=$(grep -c "window open win-browser" logs/repeat-counts.txt || true)
closes=$(grep -c "window close win-browser" logs/repeat-counts.txt || true)
echo "open and close six times: opens=$opens closes=$closes" >> logs/repeat-counts.txt
if [ "$opens" -lt 6 ] || [ "$closes" -lt 6 ]; then
  echo "the panel was not opened and closed six times: opens=$opens closes=$closes" >&2
  exit 1
fi
echo "pid after repeat: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb shell dumpsys meminfo ar.instinct.ar | grep -E "TOTAL PSS|Java Heap|Native Heap" | head -3 > logs/meminfo-repeat.txt 2>&1 || true
need_nonempty logs/meminfo-repeat.txt "meminfo-repeat"
adb logcat -d -b crash > logs/crash-repeat.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -c "panel content" > logs/repeat-count.txt 2>&1 || true
need_nonempty logs/repeat-count.txt "repeat-count"
adb shell am force-stop ar.instinct.ar

echo "== a window opens at the same rectangle every time =="
# This step used to drag a panel's handle at (288,589) and check the geometry survived a restart. The
# action pill opens a window now, not the old 520x330 panel, so that handle was not there and the drag
# went nowhere. Panels are no longer the live path at all, and their saved arrangement is only read by
# the scene-only panel opener, so what is left to prove is that a window opens where the model puts it,
# twice, with a restart in between.
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-persist-1.txt 2>&1 || true
sleep 6
tap 420 570
sleep 6
shot persist-before
adb logcat -d -s InstinctAR > logs/persist-before.txt 2>&1 || true
need logs/persist-before.txt "window open win-browser" "the action pill opened no window"
first=$(grep -o "window open win-browser [0-9]*x[0-9]* at [0-9]*,[0-9]*" logs/persist-before.txt | tail -1)
adb shell am force-stop ar.instinct.ar
sleep 1
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-persist-2.txt 2>&1 || true
sleep 6
tap 420 570
sleep 6
shot persist-restored
adb logcat -d -s InstinctAR > logs/persist-after.txt 2>&1 || true
second=$(grep -o "window open win-browser [0-9]*x[0-9]* at [0-9]*,[0-9]*" logs/persist-after.txt | tail -1)
echo "first: $first" > logs/persist-rects.txt
echo "second: $second" >> logs/persist-rects.txt
if [ -z "$first" ] || [ "$first" != "$second" ]; then
  echo "the window did not open at the same rectangle after a restart: '$first' then '$second'" >&2
  exit 1
fi
adb logcat -d -b crash > logs/crash-persist.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a press is shown before the finger lifts =="
adb shell am force-stop ar.instinct.ar
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-press.txt 2>&1 || true
sleep 6
# Hold the palm button down and capture while it is still held. A tap that has landed has to look
# like it landed, and the only moment that can be seen is between down and up.
hold down 150 690
sleep 1
shot press-feedback
hold up 150 690
sleep 2
shot press-released
adb logcat -d -s InstinctTouch | grep -E "target=palm" > logs/press-feedback.txt 2>&1 || true
need_nonempty logs/press-feedback.txt "press-feedback"
adb logcat -d -b crash > logs/crash-press.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window control answers at the edge of its 48 dp box =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows > logs/launch-targets.txt 2>&1 || true
sleep 6
# The browser window is 500 x 285 at (288, 600), so its pill sits at y 431 with glyph centres at
# x 240, 272, 304, 336. The glyphs are 20 units across inside a 36 unit pill; 23 px under the centre
# of the third one (EXPAND) is outside the paint and inside the 48 dp box a fingertip needs.
tap 304 454
sleep 3
shot target-window-glyph-edge
adb logcat -d -s InstinctTouch | grep -E "target=window:win-browser:glyph:EXPAND" > logs/target-glyph-edge.txt 2>&1 || true
need_nonempty logs/target-glyph-edge.txt "target-glyph-edge"
adb logcat -d -s InstinctAR | grep -E "window action|expanded" > logs/target-glyph-action.txt 2>&1 || true
need_nonempty logs/target-glyph-action.txt "target-glyph-action"
adb logcat -d -b crash > logs/crash-targets.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window drags from its whole grip band =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows > logs/launch-grip.txt 2>&1 || true
sleep 6
shot grip-before
# Dark chrome drags by the handle inside the bottom edge: the painted band ends at y 748 and its
# 48 dp box runs on to 761, so this starts 21 px under the paint where the old tolerance missed.
swipe 300 755 300 650 400
sleep 2
shot grip-dragged
adb logcat -d -s InstinctTouch > logs/touch-grip.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window page" > logs/content-grip.txt 2>&1 || true
need_nonempty logs/content-grip.txt "content-grip"
adb logcat -d -b crash > logs/crash-grip.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window drags by its title bar =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windowlight > logs/launch-titlebar.txt 2>&1 || true
sleep 6
shot titlebar-before
# The light window is 500 x 285 at (288, 600): its title bar is the strip y 457..487, and the drag
# has to work anywhere along it, not only over the middle.
swipe 200 462 150 410 400
sleep 2
shot titlebar-dragged
adb logcat -d -s InstinctTouch > logs/touch-titlebar.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window page" > logs/content-titlebar.txt 2>&1 || true
need_nonempty logs/content-titlebar.txt "content-titlebar"
adb logcat -d -b crash > logs/crash-titlebar.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the close button closes the window =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windowlight > logs/launch-close.txt 2>&1 || true
sleep 6
shot close-before
# The close button is the last round button in the title bar, centred at (520, 472).
tap 520 472
sleep 3
shot close-after
adb logcat -d -s InstinctTouch | grep -E "window close win-browser" > logs/window-close.txt 2>&1 || true
need_nonempty logs/window-close.txt "window-close"
adb logcat -d -s InstinctAR | grep -E "window close" > logs/window-close-app.txt 2>&1 || true
need_nonempty logs/window-close-app.txt "window-close-app"
adb logcat -d -b crash > logs/crash-close-window.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a page scrolls inside its window and the window stays put =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windowscroll > logs/launch-scroll.txt 2>&1 || true
sleep 7
shot scroll-before
for attempt in $(seq 1 20); do
  adb logcat -d -s InstinctAR | grep -E "window page" > logs/scroll-rect-before.txt 2>&1 || true
  [ -s logs/scroll-rect-before.txt ] && break
  sleep 1
done
if [ ! -s logs/scroll-rect-before.txt ]; then
  # Say what the app did instead of only that the line is missing.
  adb logcat -d -s InstinctAR > logs/scroll-diag.txt 2>&1 || true
  echo "the window never reported a placed page. Last app lines:" >&2
  tail -20 logs/scroll-diag.txt >&2
  exit 1
fi
# A swipe that starts in the middle of the page belongs to the page. The touch log must stay empty
# and the window's content rectangle must be the same before and after.
swipe_raw 288 650 288 500 400
sleep 2
shot scroll-after
adb logcat -d -s InstinctWeb | grep "page scroll" > logs/page-scroll.txt 2>&1 || true
need_nonempty logs/page-scroll.txt "page-scroll"
adb logcat -d -s InstinctTouch > logs/touch-scroll.txt 2>&1 || true
# The touch log also carries the launcher's own draw lines, so the check is that no press reached the
# overlay, not that the file has no lines at all.
need_not logs/touch-scroll.txt "DOWN " "the page gesture must not reach the overlay"
need_not logs/touch-scroll.txt "MOVE " "the page gesture must not reach the overlay"
adb logcat -d -s InstinctAR | grep -E "window page" > logs/scroll-rect-after.txt 2>&1 || true
need_nonempty logs/scroll-rect-after.txt "scroll-rect-after"
adb logcat -d -b crash > logs/crash-scroll.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== an expanded window stands in the room when the head turns =="
# EXPAND fills most of the frame, so the one thing that keeps it a window standing in the room is that
# the turn moves it. Ten degrees moves every window fifty pixels: the drawn rectangle and the page
# inside it both have to shift by that much, and the flat frame is the control for the comparison.
for turn in windowturn windowturn-turned; do
  adb shell am force-stop ar.instinct.ar
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene "$turn" > "logs/launch-$turn.txt" 2>&1 || true
  sleep 8
  shot "$turn"
  adb logcat -d -s InstinctAR | grep -E "turn yaw|window page" > "logs/$turn.txt" 2>&1 || true
  adb logcat -d -s InstinctAR | grep -E "window win-browser wasExpanded" > "logs/$turn-expanded.txt" 2>&1 || true
  adb logcat -d -b crash > "logs/crash-$turn.txt" 2>&1 || true
  adb shell am force-stop ar.instinct.ar
done

echo "== the older panel path still resizes from its corner =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-corner.txt 2>&1 || true
sleep 6
shot corner-before
# Panels keep their own corner bracket; the window architecture has no resize gesture yet, which is
# recorded in docs/LIMITS.md rather than invented here.
swipe 530 575 470 520 500
sleep 2
shot corner-resized
adb logcat -d -s InstinctTouch > logs/touch-corner.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "panel content" > logs/content-corner.txt 2>&1 || true
need_nonempty logs/content-corner.txt "content-corner"
adb logcat -d -b crash > logs/crash-corner.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a page scrolls inside its panel and the panel stays put =="
# The webscroll scene no longer exists: this step was launching a scene the app does not handle, so the
# launcher came up, there was no panel and no placement line. The panel path is still reachable through
# the webpanel scene with a url, and the scroll page ships with the app.
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel --es url 'file:///android_asset/pages/scroll.html' > logs/launch-scroll.txt 2>&1 || true
sleep 7
shot scroll-before
for attempt in $(seq 1 20); do
  adb logcat -d -s InstinctAR | grep "panel content" > logs/scroll-rect-before.txt 2>&1 || true
  [ -s logs/scroll-rect-before.txt ] && break
  sleep 1
done
need_nonempty logs/scroll-rect-before.txt "scroll-rect-before"
# A swipe that starts in the middle of the page belongs to the page. The touch log must stay empty
# and the panel's rectangle must be the same before and after.
swipe_raw 288 500 288 330 400
sleep 2
shot scroll-after
adb logcat -d -s InstinctWeb | grep "page scroll" > logs/page-scroll.txt 2>&1 || true
need_nonempty logs/page-scroll.txt "page-scroll"
adb logcat -d -s InstinctTouch > logs/touch-scroll.txt 2>&1 || true
# The touch log also carries the launcher's own draw lines, so the check is that no press reached the
# overlay, not that the file has no lines at all.
need_not logs/touch-scroll.txt "DOWN " "the page gesture must not reach the overlay"
need_not logs/touch-scroll.txt "MOVE " "the page gesture must not reach the overlay"
adb logcat -d -s InstinctAR | grep "panel content" > logs/scroll-rect-after.txt 2>&1 || true
need_nonempty logs/scroll-rect-after.txt "scroll-rect-after"
adb logcat -d -b crash > logs/crash-scroll.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
echo "== the taskbar lists every window and brings one forward =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene taskbar > logs/launch-taskbar.txt 2>&1 || true
sleep 8
shot taskbar
# Three windows, two of the same kind and one of another. The strip carries a glyph per window and no
# labels, so the two identical glyphs are told apart by the plated slot and by which window a tap raises.
# The strip is 72 tall at the bottom of the frame with 72 pitch slots centred, so the first slot's centre
# is (216, 988), and that slot belongs to the browser, which is behind the others.
tap 216 988
sleep 2
shot taskbar-raised
adb logcat -d -s InstinctTouch | grep -E "target=taskbar|taskbar raise|window raise" > logs/taskbar.txt 2>&1 || true
need logs/taskbar.txt "taskbar raise win-browser" "a tap on a taskbar slot did not bring its window forward"
need logs/taskbar.txt "window raise win-browser" "the taskbar slot raised nothing"
adb logcat -d -b crash > logs/crash-taskbar.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the taskbar at a 411 dp phone, where the numerals have to read =="
# 1080 px at density 420 is 411 dp across, the width the interface was designed against. The strip's
# numerals are the one thing whose size cannot be judged on the 576 reference frame.
adb shell wm size 1080x1920 || true
adb shell wm density 420 || true
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene taskbar > logs/launch-taskbar-phone.txt 2>&1 || true
sleep 8
shot taskbar-411dp
adb logcat -d -b crash > logs/crash-taskbar-phone.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
# Back to the capture frame, not the device default: every later step taps 576 x 1024 coordinates.
adb shell wm size 576x1024 || true
adb shell wm density 160 || true
echo "== camera passthrough: frames, rate, and the palm button over the live room =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
clear_arrangement
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-camera.txt 2>&1 || true
sleep 4
shot camera-early
sleep 12
shot camera-live
# The palm button holds its place beside the lower left of the frame: tap it closed and open again.
tap 150 690
sleep 2
shot camera-palm-closed
tap 150 690
sleep 2
shot camera-palm-reopened
echo "pid with camera: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb logcat -d -s InstinctAR | grep -E "camera bound|camera stats|camera notice|camera delivered" > logs/camera.txt 2>&1 || true
adb logcat -d -s InstinctTouch | grep "palm tap" > logs/camera-palm.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-camera.txt 2>&1 || true
adb logcat -d > logs/logcat-camera.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== camera: where the frame time goes, and what each stream costs =="
# Five scenes, each asking the app for a different camera configuration through intent extras. The
# app logs every frame the camera hands over, the gap between frames, and the cost of each stage, so
# the numbers say whether the rate is the camera's, ours, or the drawing's.
: > logs/camera-stages.txt
run_camera_scene() {
  label="$1"; shift
  adb shell am force-stop ar.instinct.ar
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity "$@" > "logs/launch-camera-$label.txt" 2>&1 || true
  sleep 14
  echo "scene $label" >> logs/camera-stages.txt
  adb logcat -d -s InstinctAR | grep -E "camera bound|camera stats" >> logs/camera-stages.txt 2>&1 || true
  adb logcat -d -b crash > "logs/crash-camera-$label.txt" 2>&1 || true
  shot "camera-$label"
  adb shell am force-stop ar.instinct.ar
}
run_camera_scene baseline
run_camera_scene free --ei throttle 0
run_camera_scene small --ei throttle 0 --ei backdrop 48
run_camera_scene one-stream --ei throttle 0 --es streams analysis
run_camera_scene preview-only --es streams preview
python3 - logs/camera-stages.txt > logs/camera-stages-check.txt 2>&1 <<'PY'
import re, sys
scenes = {}
label = None
for line in open(sys.argv[1]).read().splitlines():
    if line.startswith("scene "):
        label = line.split()[1]
        scenes.setdefault(label, [])
    elif label:
        scenes[label].append(line)
missing = [s for s in ("baseline", "free", "small", "one-stream", "preview-only") if not scenes.get(s)]
for name in ("baseline", "free", "small", "one-stream", "preview-only"):
    stats = [l for l in scenes.get(name, []) if "camera stats" in l]
    bound = [l for l in scenes.get(name, []) if "camera bound" in l]
    if bound:
        print(f"{name}: {bound[-1].split('InstinctAR: ')[-1]}")
    if stats:
        print(f"{name}: {stats[-1].split('InstinctAR: ')[-1]}")
    else:
        print(f"{name}: no camera stats line")
if missing:
    print("MISMATCH: no camera stats for " + ", ".join(missing))
    raise SystemExit(1)
print("every camera scene reported its numbers")
PY
camera_stages_fail=$?
echo "camera stages check exit=$camera_stages_fail" >> logs/camera-stages-check.txt

echo "== all ten environment slots, tapped in the menu =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
: > logs/env-slots.txt
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-env-slots.txt 2>&1 || true
sleep 6
for slot in 0 1 2 3 4 5 6 7 8 9; do
  # Five slots a row from x 47.5 with a 66 pitch, rows at y 420 and y 520.
  col=$((slot % 5))
  if [ "$slot" -lt 5 ]; then row=420; else row=520; fi
  x=$((47 + col * 66))
  tap 288 258
  sleep 2
  if [ "$slot" = "0" ]; then shot room-menu; fi
  tap "$x" "$row"
  sleep 3
  shot "room-slot-$slot"
  adb logcat -d -s InstinctAR | grep "environment selected" | tail -1 >> logs/env-slots.txt 2>&1 || true
  adb logcat -c || true
done
echo "slots logged: $(wc -l < logs/env-slots.txt)" >> logs/env-slots.txt
adb logcat -d -b crash > logs/crash-env-slots.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a panel holds its place in the room as the head turns =="
: > logs/anchor.txt
anchor_fail=0
for yaw in 0 10 -10 30; do
  adb shell am force-stop ar.instinct.ar
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel --es env beach --es yaw "$yaw" > /dev/null 2>&1 || true
  sleep 7
  shot "anchor-yaw-$yaw"
  adb logcat -d -s InstinctAR | grep -E "anchor yaw|panel content" >> logs/anchor.txt 2>&1 || true
done
# The real page has to sit inside the frame the room moved with it: four pixels in from each edge.
python3 - logs/anchor.txt > logs/anchor-check.txt 2>&1 <<'PY'
import re, sys
frames = []
placed = None
for line in open(sys.argv[1]).read().splitlines():
    m = re.search(r"anchor yaw=(-?[\d.]+) window=(-?\d+),(-?\d+),(-?\d+),(-?\d+) content=(-?\d+),(-?\d+),(-?\d+),(-?\d+) inset=(\d+)", line)
    if m:
        frames.append((float(m.group(1)),) + tuple(int(m.group(i)) for i in range(2, 11)))
    p = re.search(r"panel content (\d+)x(\d+) at (-?\d+),(-?\d+)", line)
    if p:
        placed = tuple(int(p.group(i)) for i in range(1, 5))
if not frames or not placed:
    print("missing anchor or placement line in logs/anchor.txt")
    raise SystemExit(1)
# The anchor captures run 0, 10, -10 and 30 degrees, so the frame under test is the last one.
yaw, wl, wt, wr, wb, cl, ct, cr, cb, inset = frames[-1]
w, h, px, py = placed
print(f"yaw {yaw}: frame {wl},{wt},{wr},{wb}, content {cl},{ct},{cr},{cb}, placed {w}x{h} at {px},{py} inset {inset}")
# The last capture asks for a 30 degree turn. If the scene never turned, a page can sit perfectly
# inside an unturned frame and prove nothing, so the turn itself is checked first.
turned = abs(yaw - 30.0) < 0.5
moved = frames[0][1] - wl > 100
inside = px == cl + inset and py == ct + inset
if not turned:
    print(f"MISMATCH: the scene did not turn (yaw {yaw}, expected 30.0)")
elif not moved:
    print(f"MISMATCH: the frame did not move with the room ({wl} at 30 degrees, {frames[0][1]} at 0)")
elif not inside:
    print(f"MISMATCH: the page is at {px},{py} but its content rect is {cl},{ct} with an inset of {inset}")
else:
    print("page sits inside the frame the room turned")
raise SystemExit(0 if (turned and moved and inside) else 1)
PY
anchor_fail=$?
echo "anchor check exit=$anchor_fail" >> logs/anchor-check.txt
adb logcat -d -b crash > logs/crash-anchor.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window stands in the room: a real page inside a turned window =="
: > logs/window-tilt.txt
tilt_fail=0
for yaw in 0 15 -15; do
  adb shell am force-stop ar.instinct.ar
  adb logcat -c || true
  # The page is the one inside the APK: these three frames have to contain a painted page every run, and
  # a runner with no route to a live domain made them contain an empty frame instead.
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows --es yaw "$yaw" \
    --es url 'file:///android_asset/pages/scroll.html' > logs/launch-windows-$yaw.txt 2>&1 || true
  sleep 6
  # The proof image has to contain the page, not an empty frame. Wait until the page reports itself
  # loaded rather than trusting a fixed sleep, and record whether it did. The line to wait for is
  # "web state ready": the panel's tag is InstinctWeb and that is what it prints when the page is up.
  for try in 1 2 3 4 5 6 7 8 9 10; do
    if adb logcat -d -s InstinctWeb | grep -q "web state ready"; then break; fi
    sleep 2
  done
  adb logcat -d -s InstinctWeb | grep "web state ready" | tail -1 | sed "s/^/yaw $yaw: /" >> logs/window-tilt.txt 2>&1 || true
  sleep 2
  shot "window-tilt-$yaw"
  adb logcat -d -s InstinctAR | grep -E "anchor yaw|window page|tilt window|tilt readback" >> logs/window-tilt.txt 2>&1 || true
done
# A clip is an ordinary view, not a WebView. If the clip leans and the page does not, the page is the
# thing that cannot be turned, and that is a limit to write down rather than a bug to keep chasing.
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows-two --es yaw 0 > logs/launch-window-clip.txt 2>&1 || true
sleep 9
shot window-tilt-clip
adb logcat -d -s InstinctAR | grep -E "tilt window|tilt readback|anchor yaw" >> logs/window-tilt.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-window-clip.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
adb logcat -d -b crash > logs/crash-window-tilt.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
# The window leans, so the page inside it has to lean with it and stay inside its own frame.
python3 - logs/window-tilt.txt > logs/window-tilt-check.txt 2>&1 <<'PY'
import math, re, sys

# An independent implementation of the projection, on purpose: a check that called the same code it
# is checking would agree with any bug.
RATIO = 1.9
LINE = re.compile(r"^(?:yaw (-?[\d.]+): )?(\d\d-\d\d \d\d:\d\d:\d\d\.\d+) +(\d+) +\d+ \w Instinct(AR|Web): (.*)$")


def quad(left, top, width, height, tilt):
    d = RATIO * width
    cx = left + width / 2.0
    cy = top + height / 2.0
    s = math.sin(math.radians(tilt))
    c = math.cos(math.radians(tilt))
    out = []
    for u, v in ((0, 0), (width, 0), (width, height), (0, height)):
        uc = u - width / 2.0
        vc = v - height / 2.0
        depth = d - uc * s
        out.append((cx + d * uc * c / depth, cy + d * vc / depth))
    return out


def inside(poly, p):
    sign = None
    for i in range(len(poly)):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % len(poly)]
        cross = (x2 - x1) * (p[1] - y1) - (y2 - y1) * (p[0] - x1)
        if abs(cross) < 1e-6:
            continue
        if sign is None:
            sign = cross > 0
        elif (cross > 0) != sign:
            return False
    return True


# One record per launch, keyed by the process id the line carries: a capture that logged a frame and a
# page placement is one of the three tilt frames, and the clip capture after the loop has no page in it.
launches = {}
order = []
tilt = None
for raw in open(sys.argv[1]).read().splitlines():
    m = LINE.match(raw)
    if not m:
        continue
    yaw_prefix, _ts, pid, tag, body = m.groups()
    rec = launches.setdefault(pid, {"pid": pid, "yaw": None, "loaded": False})
    if pid not in order:
        order.append(pid)
    if yaw_prefix is not None:
        rec["yaw"] = float(yaw_prefix)
    if tag == "Web" and "web state ready" in body:
        rec["loaded"] = True
    if tag == "AR" and body.startswith("anchor yaw="):
        a = re.search(r"anchor yaw=(-?[\d.]+) window=(-?\d+),(-?\d+),(-?\d+),(-?\d+) "
                      r"content=(-?\d+),(-?\d+),(-?\d+),(-?\d+) inset=(\d+)", body)
        if a:
            rec["yaw"] = float(a.group(1))
            rec["frame"] = tuple(int(a.group(i)) for i in range(2, 11))
    if tag == "AR" and body.startswith("window page "):
        p = re.search(r"window page (\d+)x(\d+) at (-?\d+),(-?\d+)", body)
        if p:
            rec["placed"] = tuple(int(p.group(i)) for i in range(1, 5))
    if tag == "AR" and body.startswith("tilt window="):
        t = re.search(r"tilt window=\S+ angle=(-?[\d.]+)", body)
        if t:
            tilt = float(t.group(1))

frames = [launches[pid] for pid in order
          if "frame" in launches[pid] and "placed" in launches[pid]]
if not frames or tilt is None:
    print(f"missing a tilt frame or the tilt angle (frames={len(frames)}, tilt={tilt})")
    raise SystemExit(1)


def frame_at(target):
    found = [f for f in frames if f["yaw"] is not None and abs(f["yaw"] - target) < 0.5]
    return found[-1] if found else None


straight, turned = frame_at(0.0), frame_at(-15.0)
if straight is None or turned is None:
    print(f"the captures are not the two frames this check compares "
          f"(yaws seen: {[f['yaw'] for f in frames]})")
    raise SystemExit(1)

wl, wt, wr, wb, cl, ct, cr, cb, inset = turned["frame"]
w, h, px, py = turned["placed"]
print(f"straight yaw 0: window {straight['frame'][0]},{straight['frame'][1]} page at "
      f"{straight['placed'][2]},{straight['placed'][3]} loaded={straight['loaded']}")
print(f"turned yaw {turned['yaw']} tilt {tilt}: window {wl},{wt},{wr},{wb} content {cl},{ct},{cr},{cb} "
      f"placed {w}x{h} at {px},{py} loaded={turned['loaded']}")
print("window quad " + " ".join(f"({x:.1f},{y:.1f})" for x, y in quad(wl, wt, wr - wl, wb - wt, tilt)))
print("content corners " + " ".join(f"({x:.1f},{y:.1f})" for x, y in
                                    quad(cl, ct, cr - cl, cb - ct, tilt)))

# The page moved with its frame: the window's shift and the page's shift have to be the same shift.
# Comparing the page's corner to the content rect's corner never held and was never the claim: the
# address bar takes a band off the top of that rect, and a leaning frame's rect is inset by the
# projection's overhang before the page is placed inside it.
dx_window = wl - straight["frame"][0]
dx_page = px - straight["placed"][2]
dy_window = wt - straight["frame"][1]
dy_page = py - straight["placed"][3]
followed = abs(dx_page - dx_window) <= 3 and abs(dy_page - dy_window) <= 3
window_quad = quad(wl, wt, wr - wl, wb - wt, tilt)
content_corners = quad(cl, ct, cr - cl, cb - ct, tilt)
contained = all(inside(window_quad, p) for p in content_corners)
print(f"window moved {dx_window},{dy_window} and the page moved {dx_page},{dy_page}")
print(f"frames whose page reported it loaded: {sum(1 for f in frames if f['loaded'])} of {len(frames)}")

if not turned["loaded"]:
    print("MISMATCH: the page never reported itself loaded in the turned frame, so these captures show "
          "a frame and not the page inside it")
elif not followed:
    print(f"MISMATCH: the page did not move with its frame (window {dx_window},{dy_window} "
          f"against page {dx_page},{dy_page})")
elif not contained:
    print("MISMATCH: the page left the window it belongs to")
else:
    print("the page moved with its frame and sits inside it")
raise SystemExit(0 if (turned["loaded"] and followed and contained) else 1)
PY
tilt_fail=$?
echo "window tilt check exit=$tilt_fail" >> logs/window-tilt-check.txt

# The log lines say where the page was put. They cannot say whether anything was drawn in it, and a
# WebView that has not painted looks exactly like one that has in the log. So the turned frame is read
# back as pixels: the page rectangle has to contain a page, not one flat colour.
tilt_rect=$(grep -o "window page [0-9]*x[0-9]* at -\?[0-9]*,[0-9]*" logs/window-tilt.txt | tail -1 \
  | sed -E 's/window page ([0-9]+)x([0-9]+) at (-?[0-9]+),(-?[0-9]+)/\3 \4 \1 \2/')
echo "page rect in the turned frame: ${tilt_rect:-none}" >> logs/window-tilt-check.txt
if ! page_pixels=$(python3 scripts/png-region.py screenshots/window-tilt--15.png $tilt_rect 2>&1); then
  echo "the turned frame has an empty page: $page_pixels" >> logs/window-tilt-check.txt
  tilt_fail=1
else
  echo "the page is drawn inside the turned frame: $page_pixels" >> logs/window-tilt-check.txt
fi
if [ "$tilt_fail" -ne 0 ]; then
  echo "the window tilt check failed, see logs/window-tilt-check.txt" >&2
  exit 1
fi

echo "== a tap on a focused window's page reaches the page =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
# Two offline pages, so no network decides whether this passes: the first carries a big link, the
# second is where it goes. A tap that lands on the link navigates, and the WebView says so itself.
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows --es yaw 0 \
  --es url file:///android_asset/tap-target.html > logs/launch-tilt-tap.txt 2>&1 || true
sleep 5
for try in 1 2 3 4 5 6 7 8 9 10; do
  if adb logcat -d -s InstinctWeb | grep -q "web state ready"; then break; fi
  sleep 2
done
shot tilt-tap-before
adb logcat -d -s InstinctAR | grep "window page" > logs/tilt-tap-rect.txt 2>&1 || true
# The link fills the whole page, so any press inside the page follows it and the only way this can fail
# is that the press never reached the page. That is what makes a lost press distinguishable from a
# press the page never got, which a small link could not.
rect=$(grep -o "window page [0-9]*x[0-9]* at [-0-9]*,[0-9]*" logs/tilt-tap-rect.txt | tail -1)
pagew=$(echo "$rect" | sed -E "s/window page ([0-9]+)x([0-9]+).*/\1/")
pageh=$(echo "$rect" | sed -E "s/window page ([0-9]+)x([0-9]+).*/\2/")
tapx=$(echo "$rect" | sed -E "s/.* at (-?[0-9]+),(-?[0-9]+)/\1/")
tapy=$(echo "$rect" | sed -E "s/.* at (-?[0-9]+),(-?[0-9]+)/\2/")
tap_raw $((tapx + pagew / 2)) $((tapy + pageh / 2))
sleep 3
if ! adb logcat -d -s InstinctWeb | grep -q "page landed.*tap-landed.html"; then
  # A press that leaves no trace on the page is the one case where a second attempt is the only way to
  # tell a lost press from a press the page never got. It is written down, and a second miss fails.
  echo "re-issuing the press on the page once: the page did not follow its link" >&2
  echo "== the press at $((tapx + pagew / 2)),$((tapy + pageh / 2)) did not navigate; one re-issue" >> logs/touch-misses.txt 2>&1 || true
  tap_raw $((tapx + pagew / 2)) $((tapy + pageh / 2))
  sleep 3
fi
shot tilt-tap-after
adb logcat -d -s InstinctWeb | grep -E "web state ready|page landed" > logs/tilt-tap.txt 2>&1 || true
adb logcat -d -s InstinctTouch > logs/tilt-tap-touch.txt 2>&1 || true
# The proof that the press reached the page is the page itself: the WebView followed the link and said
# which page it landed on. Without this line the step showed a screenshot of a page and asserted
# nothing, which is how the click-through half of the press rule stayed unproven for so long.
need logs/tilt-tap.txt "page landed file:///android_asset/tap-landed.html" "the press did not reach the page: the WebView never followed the link"
# And it reached the page as a press on an already focused window, not as a press that raised the
# window and stopped there.
need_not logs/tilt-tap-touch.txt "window raise" "the press was consumed as a raise instead of reaching the page"
adb logcat -d -b crash > logs/crash-tilt-tap.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
echo "== panel content: loading, error, retry, scroll, zoom, mute, seek =="
bash scripts/capture-panels.sh

echo "== screenshots =="
ls -la screenshots
if [ "$anchor_fail" != "0" ]; then
  echo "the page did not follow its frame"
  exit 1
fi
if [ "${tilt_fail:-0}" != "0" ]; then
  echo "the page did not lean with its window"
  exit 1
fi
if [ "${camera_stages_fail:-0}" != "0" ]; then
  echo "a camera scene reported no numbers"
  exit 1
fi
exit 0

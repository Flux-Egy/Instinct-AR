#!/usr/bin/env bash
# Runs on the CI emulator: launches the app, records logcat and any crash, then captures one
# screenshot per scene. Kept in a file because the emulator action executes each line of its inline
# script in a separate shell, which breaks multi-line loops.
set -uo pipefail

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
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch.txt 2>&1
sleep 8
echo "pid: $(adb shell pidof ar.instinct.ar || echo none)" | tee logs/pid.txt
adb logcat -d -b crash > logs/crash.txt 2>&1 || true
adb logcat -d > logs/logcat.txt 2>&1 || true
adb exec-out screencap -p > screenshots/00-launch.png || true
adb shell am force-stop ar.instinct.ar

for scene in launcher launcher-palm launcher-page2 panels dwell hand web env hud vr webpanel addapps; do
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene "$scene" > "logs/launch-$scene.txt" 2>&1 || true
  sleep 6
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
  adb exec-out screencap -p > "screenshots/$scene.png" || true
  adb logcat -d -b crash > "logs/crash-$scene.txt" 2>&1 || true
  adb shell am force-stop ar.instinct.ar
done

echo "== tap the browser tile and capture the panel it opens =="
adb logcat -c || true
adb shell am force-stop ar.instinct.ar
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-tap.txt 2>&1 || true
sleep 5
# Third action pill فتح لوحة opens a real page in a panel. Pills: three 132 wide with 12 gaps,
# centred, so the third spans x 354..486 at y 570; its centre is (420, 570).
adb shell input tap 488 224 || true
sleep 1
adb shell input tap 420 570 || true
sleep 2
adb exec-out screencap -p > screenshots/webpanel-tap-early.png || true
sleep 7
adb exec-out screencap -p > screenshots/webpanel-tap.png || true
adb logcat -d -b crash > logs/crash-tap.txt 2>&1 || true
adb logcat -d > logs/logcat-tap.txt 2>&1 || true
# Swipe to the next launcher page.
adb shell input swipe 430 370 140 370 300 || true
sleep 2
adb exec-out screencap -p > screenshots/launcher-swipe.png || true
adb shell am force-stop ar.instinct.ar

# Environment menu, then select the first slot.
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-env-menu.txt 2>&1 || true
sleep 4
adb shell input tap 288 258 || true
sleep 2
adb exec-out screencap -p > screenshots/env-menu.png || true
adb shell input tap 47 420 || true
sleep 5
adb exec-out screencap -p > screenshots/env-selected.png || true
adb logcat -d -b crash > logs/crash-env-menu.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

# Persistence: add the first app in the picker, force stop, relaunch, and read the stored list.
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene addapps > logs/launch-addapps.txt 2>&1 || true
sleep 5
adb shell input tap 288 200 || true
sleep 2
adb shell run-as ar.instinct.ar cat /data/data/ar.instinct.ar/shared_prefs/instinct_ar_launcher.xml > logs/prefs-before-restart.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
sleep 1
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-after-restart.txt 2>&1 || true
sleep 4
adb exec-out screencap -p > screenshots/launcher-after-restart.png || true
adb shell run-as ar.instinct.ar cat /data/data/ar.instinct.ar/shared_prefs/instinct_ar_launcher.xml > logs/prefs-after-restart.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

# Move and resize the panel. Each drag gets its own fresh launch, because a drag changes the panel
# geometry and the next drag's coordinates depend on it.
# Panel: 520x330 centred at (288, 430), so the handle sits at (288, 589) and the bracket at (548, 595).
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-drag.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/panel-before-drag.png || true
adb logcat -d -s InstinctAR | grep "panel content" > logs/content.txt 2>&1 || true
adb logcat -d -s InstinctWeb > logs/webview.txt 2>&1 || true
adb shell dumpsys activity top > logs/hierarchy.txt 2>&1 || true
adb shell input swipe 288 589 288 500 300 || true
sleep 2
echo "pid after move: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb exec-out screencap -p > screenshots/panel-moved.png || true
adb logcat -d -s InstinctTouch > logs/touch-move.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-move.txt 2>&1 || true
adb logcat -d > logs/logcat-move.txt 2>&1 || true

adb shell am force-stop ar.instinct.ar
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-resize.txt 2>&1 || true
sleep 6
adb shell input swipe 548 595 470 530 600 || true
sleep 2
echo "pid after resize: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb exec-out screencap -p > screenshots/panel-resized.png || true
adb logcat -d -s InstinctTouch > logs/touch-resize.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep "panel content" > logs/content-resized.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-resize.txt 2>&1 || true
adb logcat -d > logs/logcat-resize.txt 2>&1 || true

# Close the panel from its control pill (last glyph, x 352, y 241) and prove it closed.
adb shell input tap 352 241 || true
sleep 3
adb exec-out screencap -p > screenshots/webpanel-closed.png || true
adb logcat -d -b crash > logs/crash-close.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

for envslot in beach night-forest snow desert lounge stars lake dark-room day-forest; do
  adb logcat -c || true
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher --es env "$envslot" > "logs/launch-env-$envslot.txt" 2>&1 || true
  sleep 3
  adb exec-out screencap -p > "screenshots/env-$envslot.png" || true
  adb shell am force-stop ar.instinct.ar
done

echo "== crash buffers =="
cat logs/crash.txt || true
echo "== environment menu closes on a tap away from the slots =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-env-dismiss.txt 2>&1 || true
sleep 6
adb shell input tap 288 258 || true
sleep 2
adb exec-out screencap -p > screenshots/env-menu-open.png || true
adb shell input tap 500 900 || true
sleep 2
adb exec-out screencap -p > screenshots/env-menu-dismissed.png || true
adb logcat -d -s InstinctTouch | grep -E "env menu dismissed" > logs/env-dismiss.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-env-dismiss.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the page arrow turns to the next page =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-page-arrow.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/page-arrow-before.png || true
# The arrow sits at (520, 570), past the three action pills.
adb shell input tap 520 570 || true
sleep 2
adb exec-out screencap -p > screenshots/page-arrow-after.png || true
adb logcat -d -s InstinctTouch | grep "page arrow" > logs/page-arrow.txt 2>&1 || true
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
adb exec-out screencap -p > screenshots/picker-before.png || true
# Rows in the picker are 139 tall from y 70; the third row, Camera, is centred at y 275.
adb shell input tap 300 275 || true
sleep 2
# إغلاق sits at the bottom right of the dialog.
adb shell input tap 460 985 || true
sleep 2
adb exec-out screencap -p > screenshots/picker-picked.png || true
adb logcat -d -s InstinctAR | grep -E "picker " > logs/picker.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-picker.txt 2>&1 || true
adb logcat -d > logs/logcat-picker.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the خروج pill leaves the interface =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-exit.txt 2>&1 || true
sleep 6
# Three action pills: خروج spans x 78..210 at y 570, so its centre is (144, 570).
adb shell input tap 144 570 || true
sleep 3
adb exec-out screencap -p > screenshots/exit-pill.png || true
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -4 > logs/after-exit.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-exit.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== back closes the panel before leaving the app =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-back.txt 2>&1 || true
sleep 7
adb shell input keyevent 4 || true
sleep 2
adb exec-out screencap -p > screenshots/back-closes-panel.png || true
echo "pid after back: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb logcat -d -s InstinctAR | grep "back closes" > logs/back.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-back.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== tapping a tile opens the real app =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-tile.txt 2>&1 || true
sleep 6
# First tile slot: five tiles per row, the first centred at (116, 372).
adb shell input tap 116 372 || true
sleep 4
adb exec-out screencap -p > screenshots/tile-launched.png || true
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -4 > logs/after-tile-tap.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-tile.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== palm button opens and closes the launcher =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-palm.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/palm-open.png || true
# The palm button sits at (150, 690) with a 34 wide circle.
adb shell input tap 150 690 || true
sleep 2
adb exec-out screencap -p > screenshots/palm-closed.png || true
adb shell input tap 150 690 || true
sleep 2
adb exec-out screencap -p > screenshots/palm-reopened.png || true
adb logcat -d -s InstinctTouch | grep "palm tap" > logs/palm-actions.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-palm.txt 2>&1 || true
adb logcat -d > logs/logcat-palm.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== video panel: plays, pauses, closes =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene videopanel > logs/launch-videopanel.txt 2>&1 || true
sleep 7
adb exec-out screencap -p > screenshots/videopanel.png || true
adb logcat -d -s InstinctVideo > logs/video.txt 2>&1 || true
# The media pill sits above a 480x300 panel centred at (288, 430): centre y 256, seven glyphs from
# x 199.5 with a pitch of 29.5. Glyph 1 is play/pause, glyph 6 is the red close.
adb shell input tap 229 256 || true
sleep 2
adb exec-out screencap -p > screenshots/videopanel-paused.png || true
# The video pill has seven glyphs from x 199.5 with a 29.5 pitch: 0 rewind, 2 forward,
# 3 volume, 4 expand, 5 collapse, 6 close. Expanding moves the panel, and the pill goes with it, so
# collapse and close are tapped where the expanded panel puts the pill (y 86, not y 256).
adb shell input tap 200 256 || true
sleep 1
adb shell input tap 258 256 || true
sleep 1
adb shell input tap 288 256 || true
sleep 1
adb shell input tap 318 256 || true
sleep 2
adb exec-out screencap -p > screenshots/videopanel-expanded.png || true
adb shell input tap 347 86 || true
sleep 2
adb exec-out screencap -p > screenshots/videopanel-collapsed.png || true
# Dragging the media bar scrubs the clip: the bar runs from x 188 to 388 at y 592.
adb shell input swipe 200 592 380 592 400 || true
sleep 2
adb exec-out screencap -p > screenshots/videopanel-scrubbed.png || true
adb logcat -d -s InstinctAR | grep "scrub to" > logs/video-scrub.txt 2>&1 || true
adb shell input tap 376 256 || true
sleep 2
adb exec-out screencap -p > screenshots/videopanel-closed.png || true
adb logcat -d -s InstinctAR | grep "panel action" > logs/video-actions.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-videopanel.txt 2>&1 || true
adb logcat -d > logs/logcat-videopanel.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the web pill: back, then reload and expand =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-webpill.txt 2>&1 || true
sleep 7
# Four glyphs from x 199.5 with a 59 pitch at y 241: back, reload, expand, close. A fresh page has
# no history, so back closes the panel.
adb shell input tap 200 241 || true
sleep 2
adb exec-out screencap -p > screenshots/webpill-back.png || true
adb shell am force-stop ar.instinct.ar
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel >> logs/launch-webpill.txt 2>&1 || true
sleep 7
adb shell input tap 258 241 || true
sleep 3
adb exec-out screencap -p > screenshots/webpill-reloaded.png || true
adb shell input tap 318 241 || true
sleep 2
adb exec-out screencap -p > screenshots/webpill-expanded.png || true
# The expanded panel puts the pill at y 86; close is the fourth glyph.
adb shell input tap 376 86 || true
sleep 2
adb exec-out screencap -p > screenshots/webpill-closed.png || true
adb logcat -d -s InstinctAR | grep "panel action" > logs/webpill.txt 2>&1 || true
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
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-nocamera.txt 2>&1 || true
sleep 7
adb exec-out screencap -p > screenshots/no-camera.png || true
echo "pid without camera: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb logcat -d -s InstinctAR | grep -E "camera notice|camera unavailable|camera permission" > logs/no-camera.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-nocamera.txt 2>&1 || true
adb shell cmd package clear-permission-flags ar.instinct.ar android.permission.CAMERA user-set user-fixed 2>/dev/null || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb shell am force-stop ar.instinct.ar

echo "== open and close a panel six times =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-repeat.txt 2>&1 || true
sleep 6
for round in 1 2 3 4 5 6; do
  # فتح لوحة opens a panel at the default rectangle; the red X of its pill sits at (376, 241).
  adb shell input tap 420 570 || true
  sleep 3
  adb shell input tap 376 241 || true
  sleep 2
done
adb exec-out screencap -p > screenshots/panel-repeat.png || true
echo "pid after repeat: $(adb shell pidof ar.instinct.ar || echo none)" >> logs/alive.txt
adb shell dumpsys meminfo ar.instinct.ar | grep -E "TOTAL PSS|Java Heap|Native Heap" | head -3 > logs/meminfo-repeat.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-repeat.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -c "panel content" > logs/repeat-count.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== panel geometry survives a restart =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-persist-1.txt 2>&1 || true
sleep 6
# Third action pill opens a real page in a panel at the default rectangle, top edge at y 265.
adb shell input tap 420 570 || true
sleep 6
adb exec-out screencap -p > screenshots/persist-before.png || true
# Drag the panel up by its handle, which sits at (288, 589) on the default rectangle.
adb shell input swipe 288 589 288 480 400 || true
sleep 2
adb exec-out screencap -p > screenshots/persist-dragged.png || true
adb logcat -d -s InstinctTouch > logs/touch-persist-drag.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar
sleep 1
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-persist-2.txt 2>&1 || true
sleep 6
adb shell input tap 420 570 || true
sleep 6
adb exec-out screencap -p > screenshots/persist-restored.png || true
adb logcat -d -b crash > logs/crash-persist.txt 2>&1 || true
adb logcat -d > logs/logcat-persist.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a press is shown before the finger lifts =="
adb shell am force-stop ar.instinct.ar
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher > logs/launch-press.txt 2>&1 || true
sleep 6
# Hold the palm button down and capture while it is still held. A tap that has landed has to look
# like it landed, and the only moment that can be seen is between down and up.
adb shell input motionevent DOWN 150 690 || true
sleep 1
adb exec-out screencap -p > screenshots/press-feedback.png || true
adb shell input motionevent UP 150 690 || true
sleep 2
adb exec-out screencap -p > screenshots/press-released.png || true
adb logcat -d -s InstinctTouch | grep -E "target=palm" > logs/press-feedback.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-press.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window control answers at the edge of its 48 dp box =="
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows > logs/launch-targets.txt 2>&1 || true
sleep 6
# The browser window is 500 x 285 at (288, 600), so its pill sits at y 431 with glyph centres at
# x 240, 272, 304, 336. The glyphs are 20 units across inside a 36 unit pill; 23 px under the centre
# of the third one (EXPAND) is outside the paint and inside the 48 dp box a fingertip needs.
adb shell input tap 304 454 || true
sleep 3
adb exec-out screencap -p > screenshots/target-window-glyph-edge.png || true
adb logcat -d -s InstinctTouch | grep -E "target=window:win-browser:glyph:EXPAND" > logs/target-glyph-edge.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window action|expanded" > logs/target-glyph-action.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-targets.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window drags from its whole grip band =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows > logs/launch-grip.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/grip-before.png || true
# Dark chrome drags by the handle inside the bottom edge: the painted band ends at y 748 and its
# 48 dp box runs on to 761, so this starts 21 px under the paint where the old tolerance missed.
adb shell input swipe 300 755 300 650 400 || true
sleep 2
adb exec-out screencap -p > screenshots/grip-dragged.png || true
adb logcat -d -s InstinctTouch > logs/touch-grip.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window page" > logs/content-grip.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-grip.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a window drags by its title bar =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windowlight > logs/launch-titlebar.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/titlebar-before.png || true
# The light window is 500 x 285 at (288, 600): its title bar is the strip y 457..487, and the drag
# has to work anywhere along it, not only over the middle.
adb shell input swipe 200 462 150 410 400 || true
sleep 2
adb exec-out screencap -p > screenshots/titlebar-dragged.png || true
adb logcat -d -s InstinctTouch > logs/touch-titlebar.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window page" > logs/content-titlebar.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-titlebar.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the close button closes the window =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windowlight > logs/launch-close.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/close-before.png || true
# The close button is the last round button in the title bar, centred at (520, 472).
adb shell input tap 520 472 || true
sleep 3
adb exec-out screencap -p > screenshots/close-after.png || true
adb logcat -d -s InstinctTouch | grep -E "window close win-browser" > logs/window-close.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window close" > logs/window-close-app.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-close-window.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a page scrolls inside its window and the window stays put =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windowscroll > logs/launch-scroll.txt 2>&1 || true
sleep 7
adb exec-out screencap -p > screenshots/scroll-before.png || true
adb logcat -d -s InstinctAR | grep -E "window page" > logs/scroll-rect-before.txt 2>&1 || true
# A swipe that starts in the middle of the page belongs to the page. The touch log must stay empty
# and the window's content rectangle must be the same before and after.
adb shell input swipe 288 650 288 500 400 || true
sleep 2
adb exec-out screencap -p > screenshots/scroll-after.png || true
adb logcat -d -s InstinctWeb | grep "page scroll" > logs/page-scroll.txt 2>&1 || true
adb logcat -d -s InstinctTouch > logs/touch-scroll.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "window page" > logs/scroll-rect-after.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-scroll.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== the older panel path still resizes from its corner =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webpanel > logs/launch-corner.txt 2>&1 || true
sleep 6
adb exec-out screencap -p > screenshots/corner-before.png || true
# Panels keep their own corner bracket; the window architecture has no resize gesture yet, which is
# recorded in docs/LIMITS.md rather than invented here.
adb shell input swipe 530 575 470 520 500 || true
sleep 2
adb exec-out screencap -p > screenshots/corner-resized.png || true
adb logcat -d -s InstinctTouch > logs/touch-corner.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep -E "panel content" > logs/content-corner.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-corner.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

echo "== a page scrolls inside its panel and the panel stays put =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene webscroll > logs/launch-scroll.txt 2>&1 || true
sleep 7
adb exec-out screencap -p > screenshots/scroll-before.png || true
adb logcat -d -s InstinctAR | grep "panel content" > logs/scroll-rect-before.txt 2>&1 || true
# A swipe that starts in the middle of the page belongs to the page. The touch log must stay empty
# and the panel's rectangle must be the same before and after.
adb shell input swipe 288 500 288 330 400 || true
sleep 2
adb exec-out screencap -p > screenshots/scroll-after.png || true
adb logcat -d -s InstinctWeb | grep "page scroll" > logs/page-scroll.txt 2>&1 || true
adb logcat -d -s InstinctTouch > logs/touch-scroll.txt 2>&1 || true
adb logcat -d -s InstinctAR | grep "panel content" > logs/scroll-rect-after.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-scroll.txt 2>&1 || true
echo "== camera passthrough: frames, rate, and the palm button over the live room =="
adb shell am force-stop ar.instinct.ar
adb shell pm clear ar.instinct.ar >/dev/null 2>&1 || true
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-camera.txt 2>&1 || true
sleep 4
adb exec-out screencap -p > screenshots/camera-early.png || true
sleep 12
adb exec-out screencap -p > screenshots/camera-live.png || true
# The palm button holds its place beside the lower left of the frame: tap it closed and open again.
adb shell input tap 150 690 || true
sleep 2
adb exec-out screencap -p > screenshots/camera-palm-closed.png || true
adb shell input tap 150 690 || true
sleep 2
adb exec-out screencap -p > screenshots/camera-palm-reopened.png || true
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
  adb exec-out screencap -p > "screenshots/camera-$label.png" || true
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
  adb shell input tap 288 258 || true
  sleep 2
  if [ "$slot" = "0" ]; then adb exec-out screencap -p > screenshots/room-menu.png || true; fi
  adb shell input tap "$x" "$row" || true
  sleep 3
  adb exec-out screencap -p > "screenshots/room-slot-$slot.png" || true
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
  adb exec-out screencap -p > "screenshots/anchor-yaw-$yaw.png" || true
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
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows --es yaw "$yaw" > logs/launch-windows-$yaw.txt 2>&1 || true
  sleep 6
  # The proof image has to contain the page, not an empty frame. Wait until the page says it painted
  # rather than trusting a fixed sleep, and record whether it did.
  for try in 1 2 3 4 5 6 7 8 9 10; do
    if adb logcat -d -s InstinctWeb | grep -q "page finished"; then break; fi
    sleep 2
  done
  adb logcat -d -s InstinctWeb | grep "page finished" | tail -1 | sed "s/^/yaw $yaw: /" >> logs/window-tilt.txt 2>&1 || true
  sleep 2
  adb exec-out screencap -p > "screenshots/window-tilt-$yaw.png" || true
  adb logcat -d -s InstinctAR | grep -E "anchor yaw|window page|tilt window|tilt readback" >> logs/window-tilt.txt 2>&1 || true
done
# A clip is an ordinary view, not a WebView. If the clip leans and the page does not, the page is the
# thing that cannot be turned, and that is a limit to write down rather than a bug to keep chasing.
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows-two --es yaw 0 > logs/launch-window-clip.txt 2>&1 || true
sleep 9
adb exec-out screencap -p > screenshots/window-tilt-clip.png || true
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


frames = []
placed = None
tilt = None
for line in open(sys.argv[1]).read().splitlines():
    m = re.search(r"anchor yaw=(-?[\d.]+) window=(-?\d+),(-?\d+),(-?\d+),(-?\d+) content=(-?\d+),(-?\d+),(-?\d+),(-?\d+) inset=(\d+)", line)
    if m:
        frames.append((float(m.group(1)),) + tuple(int(m.group(i)) for i in range(2, 11)))
    p = re.search(r"window page (\d+)x(\d+) at (-?\d+),(-?\d+)", line)
    if p:
        placed = tuple(int(p.group(i)) for i in range(1, 5))
    t = re.search(r"tilt window=\S+ angle=(-?[\d.]+)", line)
    if t:
        tilt = float(t.group(1))

if not frames or not placed or tilt is None:
    print(f"missing anchor, placement or tilt line (frames={len(frames)}, placed={placed}, tilt={tilt})")
    raise SystemExit(1)

# The clip control appends its own anchor line after the loop, so the frame under test is the one that
# actually asked for a -15 degree turn, not whichever line came last.
turned_frames = [f for f in frames if abs(f[0] - (-15.0)) < 0.5]
if not turned_frames:
    print(f"MISMATCH: no capture asked for a -15 degree turn (yaws seen: {[f[0] for f in frames]})")
    raise SystemExit(1)
yaw, wl, wt, wr, wb, cl, ct, cr, cb, inset = turned_frames[-1]
w, h, px, py = placed
window_quad = quad(wl, wt, wr - wl, wb - wt, tilt)
content_corners = quad(cl, ct, cr - cl, cb - ct, tilt)
print(f"yaw {yaw} tilt {tilt}: window {wl},{wt},{wr},{wb} content {cl},{ct},{cr},{cb} placed {w}x{h} at {px},{py}")
print("window quad " + " ".join(f"({x:.1f},{y:.1f})" for x, y in window_quad))
painted = sum(1 for line in open(sys.argv[1]).read().splitlines() if "page finished" in line)
print(f"captures whose page reported it painted: {painted} of 3")
turned = abs(yaw - (-15.0)) < 0.5
moved = frames[0][1] - wl < -100
placed_right = px == cl + inset and py == ct + inset
contained = all(inside(window_quad, p) for p in content_corners)
if painted == 0:
    # A run where the page never painted proves the frame leans and nothing about the page. One of the
    # three is enough; none of them is not evidence.
    print("MISMATCH: the page never painted, so these captures show a frame and not the page inside it")
elif not turned:
    print(f"MISMATCH: the scene did not turn (yaw {yaw}, expected -15)")
elif not moved:
    print(f"MISMATCH: the window did not move with the room ({wl} at -15 degrees, {frames[0][1]} at 0)")
elif not placed_right:
    print(f"MISMATCH: the page is at {px},{py} but its content rect is {cl},{ct} with an inset of {inset}")
elif not contained:
    print("MISMATCH: the page left the window it belongs to")
else:
    print("the page sits inside the window the room turned")
raise SystemExit(0 if (painted > 0 and turned and moved and placed_right and contained) else 1)
PY
tilt_fail=$?
echo "window tilt check exit=$tilt_fail" >> logs/window-tilt-check.txt

echo "== a tap on a leaned window's page lands on the page =="
adb shell am force-stop ar.instinct.ar
adb logcat -c || true
# Two offline pages, so no network decides whether this passes: the first carries a big link, the
# second is where it goes. A tap that lands on the link navigates, and the WebView says so itself.
adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene windows --es yaw 0 \
  --es url file:///android_asset/tap-target.html > logs/launch-tilt-tap.txt 2>&1 || true
sleep 5
for try in 1 2 3 4 5 6 7 8 9 10; do
  if adb logcat -d -s InstinctWeb | grep -q "page finished"; then break; fi
  sleep 2
done
adb exec-out screencap -p > screenshots/tilt-tap-before.png || true
adb logcat -d -s InstinctAR | grep "window page" > logs/tilt-tap-rect.txt 2>&1 || true
# The link is drawn near the top of the page, so the tap goes just inside the page's top left corner:
# where the link is drawn, not where a flat rectangle would have put it.
rect=$(grep -o "at [-0-9]*,[0-9]*" logs/tilt-tap-rect.txt | tail -1 | sed "s/at //")
tapx=$(echo "$rect" | cut -d, -f1)
tapy=$(echo "$rect" | cut -d, -f2)
adb shell input tap $((tapx + 90)) $((tapy + 60)) || true
sleep 3
adb exec-out screencap -p > screenshots/tilt-tap-after.png || true
adb logcat -d -s InstinctWeb | grep "page finished" > logs/tilt-tap.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-tilt-tap.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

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

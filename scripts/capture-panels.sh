#!/usr/bin/env bash
# Panel content paths: the web panel's own loading, error and retry states, scrolling and zooming a
# real page, and the video panel's mute, seek and failure state.
#
# Every step launches the app, reaches the path by a tap or by the intent extra that feeds it, and
# leaves a capture plus a log line from the same run. The CHECK lines at the end say which of those
# log lines this run actually produced, so a reader does not have to infer it from a picture.
#
# Kept in its own file because the emulator action runs each line of an inline script in a separate
# shell, which breaks loops and functions.
set -uo pipefail

PKG=ar.instinct.ar
mkdir -p screenshots logs
: > logs/panel-checks.txt

# start <logfile> [am start extras...]
start() {
  local log="$1"
  shift
  adb shell am force-stop "$PKG" >/dev/null 2>&1 || true
  adb logcat -c >/dev/null 2>&1 || true
  adb shell am start -W -n "$PKG/.MainActivity" "$@" > "$log" 2>&1 || true
}

check() { # check <label> <pattern> <file>
  if grep -q -- "$2" "$3" 2>/dev/null; then
    echo "CHECK ok $1" | tee -a logs/panel-checks.txt
  else
    echo "CHECK missing $1 ($3 has no '$2')" | tee -a logs/panel-checks.txt
  fi
}

echo "== web panel: the page is loading =="
# A page has to take long enough to see its loading state. An unroutable address fails at once on
# the emulator, and adb reverse did not give the app a listener, so the network itself is slowed
# here: the emulator console can cap the link to a GSM profile, which makes a real page take many
# seconds. Both attempts are logged so the run says which one produced the state.
adb reverse tcp:8099 tcp:8099 > logs/web-loading-reverse.txt 2>&1 || true
adb reverse --list >> logs/web-loading-reverse.txt 2>&1 || true
adb emu network delay gprs > logs/web-loading-network.txt 2>&1 || true
adb emu network speed gsm >> logs/web-loading-network.txt 2>&1 || true
adb emu network status >> logs/web-loading-network.txt 2>&1 || true
start logs/launch-web-loading.txt --es scene webpanel --es url 'https://en.wikipedia.org/wiki/Operating_system'
sleep 5
adb exec-out screencap -p > screenshots/web-loading.png || true
adb logcat -d -s InstinctWeb > logs/web-loading.txt 2>&1 || true
adb emu network delay none >> logs/web-loading-network.txt 2>&1 || true
adb emu network speed full >> logs/web-loading-network.txt 2>&1 || true
adb reverse --remove tcp:8099 >/dev/null 2>&1 || true
adb logcat -d -b crash > logs/crash-web-loading.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== web panel: the page cannot be reached, then retry =="
# Port 9 refuses the connection immediately, which is the error path rather than a slow one.
start logs/launch-web-error.txt --es scene webpanel --es url 'http://127.0.0.1:9/'
sleep 6
adb exec-out screencap -p > screenshots/web-error.png || true
adb logcat -d -s InstinctWeb > logs/web-error.txt 2>&1 || true
# The retry control is centred in the panel's content rectangle, which is x 32..544, y 269..581 for
# the default panel; its button sits just below the middle, at (288, 460).
adb shell input tap 288 460 || true
sleep 4
adb exec-out screencap -p > screenshots/web-error-retry.png || true
adb logcat -d -s InstinctWeb > logs/web-error-retry.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-web-error.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== web panel: a real page scrolls and zooms =="
start logs/launch-web-scroll.txt --es scene webpanel --es url 'https://en.wikipedia.org/wiki/Operating_system'
sleep 12
adb exec-out screencap -p > screenshots/web-scroll-before.png || true
adb logcat -d -s InstinctWeb > logs/web-scroll-before.txt 2>&1 || true
# A swipe inside the content rectangle scrolls the page itself. The panel's handle, corner bracket
# and control pill all sit outside that rectangle, so the drag cannot be taken by the frame.
adb shell input swipe 288 500 288 330 400 || true
sleep 3
adb exec-out screencap -p > screenshots/web-scrolled.png || true
adb logcat -d -s InstinctWeb > logs/web-scrolled.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-web-scroll.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== web panel: a page zooms =="
# Double-tap zoom only applies to a page wider than the viewport. example.com has no viewport meta,
# so it lays out wide and the double tap zooms in instead of following a link; on the Wikipedia page
# the same double tap landed on a link and navigated, which is why this gets its own page and its
# own launch.
start logs/launch-web-zoom.txt --es scene webpanel --es url 'https://example.com'
sleep 10
adb logcat -d -s InstinctWeb > logs/web-zoom-before.txt 2>&1 || true
adb shell "input swipe 500 520 500 520 20; input swipe 500 520 500 520 20" || true
sleep 3
adb exec-out screencap -p > screenshots/web-zoomed.png || true
adb logcat -d -s InstinctWeb > logs/web-zoomed.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-web-zoom.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== video panel: mute, then unmute =="
start logs/launch-video-mute.txt --es scene videopanel
sleep 8
adb exec-out screencap -p > screenshots/video-audio-on.png || true
adb logcat -d -s InstinctVideo > logs/video-audio-on.txt 2>&1 || true
# Seven glyphs from x 199.5 with a 29.5 pitch at y 256: the fourth is the volume glyph.
adb shell input tap 288 256 || true
sleep 2
adb exec-out screencap -p > screenshots/video-muted.png || true
adb logcat -d -s InstinctVideo > logs/video-muted.txt 2>&1 || true
adb shell input tap 288 256 || true
sleep 2
adb exec-out screencap -p > screenshots/video-unmuted.png || true
adb logcat -d -s InstinctVideo > logs/video-unmuted.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-video-mute.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== video panel: seek forward and back =="
start logs/launch-video-seek.txt --es scene videopanel
sleep 8
adb logcat -d -s InstinctVideo > logs/video-seek-before.txt 2>&1 || true
# Glyph 2 at x 258.5 is forward, glyph 1 at x 199.5 is rewind.
adb shell input tap 258 256 || true
sleep 2
adb exec-out screencap -p > screenshots/video-seek-forward.png || true
adb logcat -d -s InstinctVideo > logs/video-seek-forward.txt 2>&1 || true
adb shell input tap 200 256 || true
sleep 2
adb exec-out screencap -p > screenshots/video-seek-back.png || true
adb logcat -d -s InstinctVideo > logs/video-seek-back.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-video-seek.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== video panel: a clip that will not play says so =="
start logs/launch-video-error.txt --es scene videopanel --es asset 'media/missing-clip.mp4'
sleep 6
adb exec-out screencap -p > screenshots/video-error.png || true
adb logcat -d -s InstinctVideo > logs/video-error.txt 2>&1 || true
# The retry control is centred in the video content rectangle, x 52..524, y 284..566.
adb shell input tap 288 460 || true
sleep 3
adb exec-out screencap -p > screenshots/video-error-retry.png || true
adb logcat -d -s InstinctVideo > logs/video-error-retry.txt 2>&1 || true
echo "pid after the video error state: $(adb shell pidof "$PKG" || echo none)" >> logs/alive.txt
adb logcat -d -b crash > logs/crash-video-error.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== an installed app inside a panel =="
start logs/launch-app-panel.txt --es scene apppanel --es pkg com.android.settings
sleep 10
adb exec-out screencap -p > screenshots/app-panel.png || true
adb logcat -d -s InstinctAppPanel > logs/app-panel.txt 2>&1 || true
# Which display the system actually put the app on: a panel-hosted app resumes on a display other
# than the phone's own, and our own activity stays resumed on display 0.
adb shell dumpsys activity activities > logs/app-panel-activities.txt 2>&1 || true
grep -E "^ *Display #|mResumedActivity|topResumedActivity" logs/app-panel-activities.txt \
  | head -20 > logs/app-panel-displays.txt 2>&1 || true
echo "pid with an app in a panel: $(adb shell pidof "$PKG" || echo none)" >> logs/alive.txt
adb logcat -d -b crash > logs/crash-app-panel.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== video panel: leaving the interface pauses the clip, coming back resumes it =="
start logs/launch-video-background.txt --es scene videopanel
sleep 8
adb logcat -d -s InstinctVideo > logs/video-background-before.txt 2>&1 || true
# Home puts the interface in the background with the clip still open. NEW_TASK plus SINGLE_TOP
# brings the same task back to the front instead of building a second interface without a panel.
adb shell input keyevent 3 || true
sleep 3
adb logcat -d -s InstinctVideo > logs/video-background-home.txt 2>&1 || true
echo "pid in background: $(adb shell pidof "$PKG" || echo none)" >> logs/alive.txt
adb shell am start -n "$PKG/.MainActivity" -f 0x30000000 > logs/launch-video-background-return.txt 2>&1 || true
sleep 5
adb logcat -d -s InstinctVideo > logs/video-background-return.txt 2>&1 || true
adb exec-out screencap -p > screenshots/video-background-return.png || true
adb logcat -d -b crash > logs/crash-video-background.txt 2>&1 || true
adb shell am force-stop "$PKG"

echo "== what this run actually produced =="
if grep -q "web state loading" logs/web-loading.txt 2>/dev/null &&
   ! grep -q "web state error" logs/web-loading.txt 2>/dev/null; then
  echo "CHECK ok web-loading" | tee -a logs/panel-checks.txt
else
  echo "CHECK missing web-loading (the panel left its loading state during the capture)" | tee -a logs/panel-checks.txt
fi
check web-error "web state error" logs/web-error.txt
check web-retry "web retry tap" logs/web-error-retry.txt
check web-ready "web state ready" logs/web-scroll-before.txt
check web-scrolled "web metric y=[1-9]" logs/web-scrolled.txt
first_scale=$(grep -o 'scale=[0-9.]*' logs/web-zoom-before.txt 2>/dev/null | tail -1 | cut -d= -f2)
last_scale=$(grep -o 'scale=[0-9.]*' logs/web-zoomed.txt 2>/dev/null | tail -1 | cut -d= -f2)
if [ -n "$first_scale" ] && [ -n "$last_scale" ] && [ "$first_scale" != "$last_scale" ]; then
  echo "CHECK ok web-zoom $first_scale -> $last_scale" | tee -a logs/panel-checks.txt
else
  echo "CHECK missing web-zoom ($first_scale -> $last_scale)" | tee -a logs/panel-checks.txt
fi
check video-mute "video mute on" logs/video-muted.txt
check video-unmute "video mute off" logs/video-unmuted.txt
check video-seek-forward "video seek" logs/video-seek-forward.txt
check video-seek-back "video seek" logs/video-seek-back.txt
check video-error "video state error" logs/video-error.txt
check video-retry "video retry tap" logs/video-error-retry.txt
check video-background-pause "video pause at" logs/video-background-home.txt
check video-background-resume "video play at" logs/video-background-return.txt
check app-panel-refused "app panel state error" logs/app-panel.txt
check app-panel-denied "Permission Denial" logs/app-panel.txt

crashes=0
for f in logs/crash-web-loading.txt logs/crash-web-error.txt logs/crash-web-scroll.txt \
         logs/crash-web-zoom.txt logs/crash-video-mute.txt logs/crash-video-seek.txt \
         logs/crash-video-error.txt \
         logs/crash-app-panel.txt logs/crash-video-background.txt; do
  if grep -q . "$f" 2>/dev/null; then
    crashes=$((crashes + 1))
    echo "CHECK crash $f" | tee -a logs/panel-checks.txt
  fi
done
if [ "$crashes" -eq 0 ]; then
  echo "CHECK ok crash-buffers-empty" | tee -a logs/panel-checks.txt
fi

exit 0

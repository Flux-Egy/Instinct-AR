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
# 10.255.255.1 answers no connection and never refuses one, so the page sits in its loading state
# long enough to capture. This is the state a user sees on a slow page, made repeatable.
start logs/launch-web-loading.txt --es scene webpanel --es url 'http://10.255.255.1/'
sleep 5
adb exec-out screencap -p > screenshots/web-loading.png || true
adb logcat -d -s InstinctWeb > logs/web-loading.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-web-loading.txt 2>&1 || true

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
# Two taps in one shell command land inside the double-tap window, which zooms the page in.
adb shell "input tap 288 430; input tap 288 430" || true
sleep 3
adb exec-out screencap -p > screenshots/web-zoomed.png || true
adb logcat -d -s InstinctWeb > logs/web-zoomed.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-web-scroll.txt 2>&1 || true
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

echo "== what this run actually produced =="
check web-loading "web state loading" logs/web-loading.txt
check web-error "web state error" logs/web-error.txt
check web-retry "web retry tap" logs/web-error-retry.txt
check web-ready "web state ready" logs/web-scroll-before.txt
check web-scrolled "web metric y=[1-9]" logs/web-scrolled.txt
first_scale=$(grep -o 'scale=[0-9.]*' logs/web-scroll-before.txt 2>/dev/null | head -1 | cut -d= -f2)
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

crashes=0
for f in logs/crash-web-loading.txt logs/crash-web-error.txt logs/crash-web-scroll.txt \
         logs/crash-video-mute.txt logs/crash-video-seek.txt logs/crash-video-error.txt; do
  if grep -q . "$f" 2>/dev/null; then
    crashes=$((crashes + 1))
    echo "CHECK crash $f" | tee -a logs/panel-checks.txt
  fi
done
if [ "$crashes" -eq 0 ]; then
  echo "CHECK ok crash-buffers-empty" | tee -a logs/panel-checks.txt
fi

exit 0

#!/usr/bin/env bash
# Runs every capture script on the CI emulator, in the order that puts the window strip and control
# steps first, and fails if any of them failed.
#
# It exists as one file because the emulator action runs each line of its inline script in a separate
# shell: a `failed=0` on one line and `exit $failed` on another are two different shells, so the
# failure never survived to the end and a red capture step passed as a green run. One script, one
# shell, one exit code.
set -uo pipefail

# The app has to be on the device before the first script runs: capture-windows.sh now runs first, and
# it used to start before capture-scenes.sh had installed anything, so every tap in it went to a
# device with no app and its first step passed on a screenshot of an empty screen.
adb install -r apk/*.apk || { echo "the debug APK did not install" >&2; exit 1; }
adb shell wm size 576x1024
adb shell wm density 160
# The immersive "Viewing full screen" card sits over the top of the frame and eats taps there: a pill
# at y 58 was under it and the press never reached the app. Confirmed here, before any script runs.
adb shell settings put secure immersive_mode_confirmations confirmed || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true

failed=0
bash scripts/capture-windows.sh || failed=1
bash scripts/capture-scenes.sh || failed=1
# The stability gate measures start time, frame budget, memory and background behaviour on the same
# build, and fails the run on a regression against the recorded baseline.
bash scripts/stability-check.sh || failed=1
bash scripts/release-check.sh || failed=1

# How many synthetic presses left no touch line at all this run. The harness re-issues a lost press
# once and records it; this line is the number to compare between runs.
misses=$(grep -c "^== " logs/touch-misses.txt 2>/dev/null || true)
echo "synthetic presses that left no touch line: ${misses:-0} (logs/touch-misses.txt)"
relaunches=$(grep -c "^== " logs/app-relaunches.txt 2>/dev/null || true)
echo "scenes relaunched because the app process was gone: ${relaunches:-0} (logs/app-relaunches.txt)"

if [ "$failed" -ne 0 ]; then
  echo "at least one capture script failed: the evidence above is everything that did happen" >&2
  exit 1
fi
echo "every capture script finished and every check in them held"
exit 0

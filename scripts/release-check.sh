#!/usr/bin/env bash
# Runs after the scene captures on the same emulator: installs the signed stable build, launches it
# once and records whether it came up, so the release APK is never handed over untried.
set -uo pipefail

# Every capture is checked: see scripts/capture-lib.sh.
source "$(dirname "$0")/capture-lib.sh"

mkdir -p screenshots logs
adb uninstall ar.instinct.ar >/dev/null 2>&1 || true
adb install -r release/*.apk || exit 1
adb shell wm size 576x1024
adb shell wm density 160
adb shell pm grant ar.instinct.ar android.permission.CAMERA 2>/dev/null || true
adb shell settings put secure immersive_mode_confirmations confirmed || true
adb logcat -c || true
adb shell am start -W -n ar.instinct.ar/.MainActivity > logs/launch-release.txt 2>&1 || true
sleep 8
shot release-launch
pid=$(adb shell pidof ar.instinct.ar || echo none)
echo "release pid: $pid" > logs/release-pid.txt
# The release build is handed over only if it came up: a signed APK that installs and dies is not a build.
case "$pid" in
  ''|none) echo "the release build did not stay up: no pid after launch" >&2; exit 1 ;;
esac
adb shell dumpsys package ar.instinct.ar | grep -E "versionName|firstInstallTime|flags" | head -4 > logs/release-package.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-release.txt 2>&1 || { echo "crash buffer read failed" >&2; exit 1; }
if grep -qE "FATAL EXCEPTION|AndroidRuntime" logs/crash-release.txt; then
  echo "the release build crashed on launch: see logs/crash-release.txt" >&2; exit 1
fi
adb logcat -d > logs/logcat-release.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

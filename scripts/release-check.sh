#!/usr/bin/env bash
# Runs after the scene captures on the same emulator: installs the signed stable build, launches it
# once and records whether it came up, so the release APK is never handed over untried.
set -uo pipefail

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
adb exec-out screencap -p > screenshots/release-launch.png || true
echo "release pid: $(adb shell pidof ar.instinct.ar || echo none)" > logs/release-pid.txt
adb shell dumpsys package ar.instinct.ar | grep -E "versionName|firstInstallTime|flags" | head -4 > logs/release-package.txt 2>&1 || true
adb logcat -d -b crash > logs/crash-release.txt 2>&1 || true
adb logcat -d > logs/logcat-release.txt 2>&1 || true
adb shell am force-stop ar.instinct.ar

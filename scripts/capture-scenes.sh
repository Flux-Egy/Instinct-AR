#!/usr/bin/env bash
# Runs on the CI emulator: installs the debug APK and captures one screenshot per scene.
# Kept in a file because the emulator action executes each line of its inline script separately,
# which breaks multi-line loops.
set -euo pipefail

adb install -r apk/*.apk
adb shell pm grant ar.instinct.ar android.permission.CAMERA || true
adb shell wm size 576x1024
adb shell wm density 160
mkdir -p screenshots

for scene in launcher launcher-palm launcher-page2 panels dwell hand web env hud vr; do
  adb shell am force-stop ar.instinct.ar
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene "$scene" >/dev/null
  sleep 3
  adb exec-out screencap -p > "screenshots/$scene.png"
done

for envslot in beach night-forest snow desert lounge stars lake dark-room day-forest; do
  adb shell am force-stop ar.instinct.ar
  adb shell am start -W -n ar.instinct.ar/.MainActivity --es scene launcher --es env "$envslot" >/dev/null
  sleep 3
  adb exec-out screencap -p > "screenshots/env-$envslot.png"
done

ls -la screenshots

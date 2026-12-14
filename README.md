# Instinct-AR

A native Android app that draws floating panels over the live rear-camera view of a real room and
lets one person control them by head gaze, hand gestures, a game controller, or touch, including
with the phone worn in a phone-holder VR viewer.

The visual and interaction design is reproduced from a seven-clip reference series. `docs/UI-SPEC.md`
records every surface with the clip and timestamp it comes from. Nothing in this repository contains
reference video, frames or pixels, and nothing derived from them is committed.

## Status (honest)

| Area | State | How it was checked |
|---|---|---|
| Layout constants, scene model, painter | Implemented | 19 unit tests pass locally (`:core:test`) |
| Launcher, panel chrome, cursor and dwell ring, hand overlay drawing, HUD, environment menu, VR split | Implemented as drawing code | Rendered to PNG by `:preview` and inspected |
| Android app shell, camera passthrough, head-rotation offset | Implemented | `:app:assembleDebug` builds a debug APK locally (4.1 MB) |
| Environment backdrops (nine CC0 360 panoramas, yaw pan, seam wrap) | Implemented as drawing code | Rendered to PNG by `:preview`, inspected |
| Real app icons and user-added apps | Implemented | Launcher reads the device's launchable apps through PackageManager; the picker adds one and it is persisted | 
| Frosted glass backdrop | Implemented | 96x170 blurred copy of the camera frame under each glass surface; no full-frame blur |
| Hand tracking (MediaPipe), gaze target selection, live panel content, the games, keyboard, controller, voice, laptop share | Not implemented yet | Nothing claimed |
| On-device behaviour, latency under 50 ms, heat, viewer use | Not tested | No device in this environment |

The preview images come from the same `ScenePainter` the phone runs, but they are not device
captures. They prove layout and painting, not runtime behaviour. Any claim about the app running on
a phone needs a capture from that phone.

## Build

```
./gradlew :core:test          # unit tests, no Android SDK needed
./gradlew :preview:run        # writes preview/preview-out/*.png
./gradlew :app:assembleDebug  # debug APK at app/build/outputs/apk/debug/
```

The Android build needs JDK 17 and an Android SDK with platform 34 and build-tools 34.0.0.

## Screenshot mode

`MainActivity` accepts an intent extra so a fixed scene can be captured on an emulator:

```
adb shell am start -n ar.instinct.ar/.MainActivity --es scene launcher
```

Scene names: `launcher`, `launcher-palm`, `launcher-page2`, `panels`, `dwell`, `hand`, `web`, `env`,
`hud`, `vr`, and `addapps` (opens the app picker). Add `--es env <slot>` to place a panorama behind
the interface. In this mode the camera is not opened and a neutral background is drawn, so the
capture is deterministic. It is a capture aid, not evidence that the camera or hand tracking works.

## CI

`.github/workflows/android.yml` runs the unit tests, the preview renderer and the debug APK, then
boots an Android emulator, installs the APK, captures every scene and uploads the screenshots as an
artifact. CI proves the project builds and the UI paints; it does not prove device behaviour.

## Docs

- `docs/UI-SPEC.md` - the reference-grounded visual and interaction specification.
- `docs/PHASES.md` - what is built, what is next, and what each phase gates.
- `docs/LIMITS.md` - hardware and evidence limits that must stay visible.
- `docs/fidelity/INDEX.md` - per-surface comparison status.

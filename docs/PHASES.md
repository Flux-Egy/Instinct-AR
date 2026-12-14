# Phases

Phase gates follow the v5 build prompt. A phase is done when its gate passes on a real device, not
when it compiles.

## Phase 1 - shell, painter, camera (current)

Built:
- `:core` layout specification, scene model, hit testing, dwell timing, launcher and environment
  catalogues, and the shared `ScenePainter`.
- `:preview` desktop renderer for ten scenes.
- `:app` single activity, CameraX rear-camera passthrough, overlay painting, head-rotation offset for
  panels, screenshot mode.

Gate: unit tests green, debug APK builds, previews inspected. **Device gate open**: the app has not
been run on a phone here, so no on-device claim is made.

## Phase 2 - gaze and dwell input

Wire the rotation vector to a real gaze target: project the centre ray, hit test panels and chrome,
drive `DwellController`, fire selection once per target. Needs a device for the dwell-feel gate.

## Phase 3 - hand tracking

MediaPipe hand landmarks into `HandState`, pinch detection, point-to-select, pinch-drag on the handle
bar and the corner bracket, palm button. Overlay must be toggleable without losing hand control
(07 00:00-00:07 shows hand control with no skeleton drawn).

## Phase 4 - live panel content

Video, WebView and image content inside panels, with the media and browser chrome wired to it.

## Phase 5 - environments, HUD, games, VR

Environment scenes, in-world HUD, the two own games, and the per-eye stereo view.

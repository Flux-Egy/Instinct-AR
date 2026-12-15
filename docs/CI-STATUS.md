# CI status

The workflow exists and is valid, but **no run has started a runner yet**.

## What the API shows

Both runs (push of `327a52c` and of `26df6be`) completed with `failure` in about 3 seconds:

- `runner_name` is empty for the build job and null for the screenshot job.
- `steps` is empty: no step ever executed.
- The timing API reports `total_ms: 0` for both jobs.
- `artifacts` lists nothing, so no screenshot or APK artifact was produced.
- `actions/permissions` on the repo returns `enabled: true, allowed_actions: all`.

A job that fails in three seconds with no runner and no steps did not fail on the code. It was never
picked up. On GitHub-hosted runners that means the account cannot start a hosted runner for this
repository, which is a billing or plan condition for private repositories (included Actions minutes
exhausted, or a spending limit set to zero with no payment method). Public repositories use free
minutes, which is why this did not appear before the repository was made private.

## What cannot be read with the current token

The fine-grained token holds `Contents` and `Workflows` only. Reading run logs, check annotations and
artifacts needs `Actions: Read`, so the exact runner error message cannot be read from here. The
timing and jobs endpoints above only need admin access to the repository, which is why they worked.

## What fixes it

1. In GitHub: Settings, Billing and plans, confirm Actions has available minutes and a spending limit
   above zero for private repositories. This is an account action; nothing in the repo changes it.
2. Add `Actions: Read` (and `Checks: Read` if annotations are wanted) to the existing token so the
   logs and the screenshot artifacts can be fetched.
3. Once a runner starts, the screenshot job installs the APK on an emulator, captures ten scenes and
   nine environments, and uploads them as the `app-screenshots` artifact.

Local evidence until then: `./gradlew :core:test :preview:run :app:assembleDebug` passes from a clean
clone of this repository, and `preview/preview-out/*.png` holds the app painter's own renders. Those
are local renders, not CI, and not device captures.

## Update: CI green, launch crash found and fixed

- The repository is public again, which is what unblocked the runner. Private runs failed before any step started; public runs get a runner.
- Gradle heap raised to 2048m in `gradle.properties`; the Android compile needed it.
- The emulator job runs `scripts/capture-scenes.sh` (the emulator action executes each line of an inline script in its own shell, so loops must live in a file).
- The first installed build crashed on launch with `java.lang.StackOverflowError` in `OverlayView.rebuildLauncher` / `OverlayView.setScene`. The `scene` setter called the merge, and the merge assigned `scene` again. Fixed with a re-entry guard plus an equality check; the emulator now logs the startup markers and stays up.
- CI artifacts per run: `app-debug-apk`, `layout-previews`, `unit-test-results`, `emulator-screenshots` (screenshots plus `logs/`, including `crash.txt` and `logcat.txt`).

## Update: panels with real content, drags, pill actions, persistence

- A web panel shows a real page in a `WebView` above the painter, inset from the frame so the handle,
  the corner bracket and the control pill stay draggable. The page is sized from the live scene and
  re-synced on layout and after every drag; sizing it from `drawnScene` before the first draw hid it.
- A video panel plays `assets/media/clip-demo.mp4`, an original clip made for this project. No frame
  or pixel of the reference clips is in the repo.
- Dragging the handle moves a panel, dragging the corner bracket resizes it from the opposite corner,
  and the geometry is saved and reopened on the next launch. CI proves the reopen across a process
  restart by comparing the content rectangle before and after.
- Every glyph on the control pill acts: close, back, reload, expand and collapse on a web panel;
  play or pause, rewind, forward, mute, expand, collapse and close on a video panel.
- Each of those paths has its own CI capture and its own touch log line (`InstinctTouch`,
  `InstinctAR: panel action`, `InstinctVideo`).

## What CI taps on every push

Every line below is a step in `scripts/capture-scenes.sh` that ends with a capture, a log line and a
crash-buffer check. The evidence for each lives in the `emulator-screenshots` artifact.

| Path | How it is exercised | Evidence in the artifact |
| --- | --- | --- |
| Launch, live | plain `am start`, no extras | `00-launch.png`, `logs/crash.txt` |
| Launch, every scene | one launch per scene name | `screenshots/<scene>.png`, `logs/crash-<scene>.txt` |
| Launcher tile opens an installed app | tap the first slot | `logs/after-tile-tap.txt` names that app's activity |
| Launcher page swipe | swipe across the tiles | `launcher-swipe.png` |
| Environment menu | tap the top pill's middle glyph | `env-menu.png` |
| Environment slot | tap a thumbnail | `env-selected.png` |
| Palm button closes and reopens | two taps at (150, 690) | `palm-open/closed/reopened.png`, `logs/palm-actions.txt` |
| خروج pill | tap (144, 570) | `logs/after-exit.txt` names the system launcher |
| App list from the top pill | tap the grid glyph | picker dialog opens |
| Picker lists every app | open the picker | `logs/picker.txt`: `picker items 17` |
| Picker pick pins an app | tap the Camera row | `picker-picked.png`, `picker pick ... total=1` |
| فتح لوحة pill opens a panel | tap (420, 570) | `webpanel-tap.png` |
| Web panel with a real page | scene `webpanel` | `panel-before-drag.png`, `logs/webview.txt` |
| Panel move | drag the handle | `panel-moved.png`, `logs/touch-move.txt` |
| Panel resize from the corner | drag the bracket | `panel-resized.png`, `logs/touch-resize.txt` |
| Panel geometry survives a restart | drag, force-stop, relaunch | `persist-restored.png`, `logs/logcat-persist.txt` |
| Video panel plays | scene `videopanel` | `videopanel.png`, `logs/video.txt` |
| Panel pill: play or pause | tap glyph 1 | `videopanel-paused.png`, `logs/video-actions.txt` |
| Panel pill: close | tap the red X | `videopanel-closed.png` |
| Web panel: loading state | a listener that accepts and never answers, through adb reverse, with a server that answers late as the second route | `web-loading.png`, `logs/web-loading.txt`, `logs/web-loading-route.txt` |
| Web panel: unreachable page, then retry | page pointed at a refused port, then tap the retry control | `web-error.png`, `web-error-retry.png`, `logs/web-error-retry.txt` |
| Web panel: a real page scrolls | swipe inside the content rectangle | `web-scrolled.png`, `logs/web-scrolled.txt` |
| Video panel: mute and unmute | tap the volume glyph twice | `video-muted.png`, `video-unmuted.png`, `logs/video-muted.txt` |
| Video panel: seek forward and back | tap the forward glyph, then rewind | `video-seek-forward.png`, `video-seek-back.png`, `logs/video-seek-forward.txt` |
| Video panel: a clip that will not play | clip extra pointing at a missing asset | `video-error.png`, `logs/video-error.txt` |
| Video panel: home pauses the clip, return resumes it | home, then NEW_TASK + SINGLE_TOP back | `video-background-return.png`, `logs/video-background-home.txt`, `logs/video-background-return.txt` |
| Browser window: tab strip | tap the second tab, the plus, then the fourth tab's cross | `strip-second-tab.png`, `strip-new-tab.png`, `strip-tab-closed.png`, `logs/strip-second-tab.txt` |
| Browser window: address bar | the band above the page, following the tab and the page | `logs/strip-second-tab.txt` (`address <host>`), `logs/strip-new-tab.txt` |
| Media window: control bar | tap its play and then its mute | `controlbar-paused.png`, `controlbar-muted.png`, `logs/controlbar-paused.txt` |

## Update: touch, for a phone held in the hand

The interface was drawn for gaze and hand tracking, so its controls are thinner than a fingertip: an
action pill is 30 reference pixels tall, which is 21 dp on a 411 dp phone, and a window's close button
is 24 units across. Nothing painted changed. Every control now gets a hit box grown around the pixels
it is drawn on until it is at least 48 dp across
(`core/src/main/kotlin/ar/instinct/core/Touch.kt`).

- `Touch` is the app's only hit test. `OverlayView` asks it what a touch landed on, and the window
  layer keeps no second one: `WindowPainter` paints and nothing else, and `WindowChrome.pillHit` is
  gone. Every window rectangle comes from the chrome style, so the glyph a finger lands on and the
  glyph that was drawn there cannot disagree: the drag strip is `dragRect` (the title bar in one
  style, the handle band inside the bottom edge in the other), the close control is `closeRect`, the
  pill glyph centres are `pillGlyphCenter`, and the content slot is `contentRect`.
- A turned window is hit where it is drawn. `feat/room`'s `Projection` owns that maths: a window
  target's box is stored in window space and a tap is projected back into it, so nothing here
  re-derives a perspective. A flat window is the plain rectangle, exactly as before. The tilt comes
  from one function in `Touch`; when the room branch gives a window the field for it, that is the one
  line that changes.
- A tap resolves to exactly one named target and the log says which:
  `target=window:win-browser:glyph:EXPAND`, `target=window:win-browser:drag`, `target=window:win-browser:close`,
  `target=palm`. Window targets carry the window's z-order, so a tap inside a window in front never
  reaches the one behind it.
- A press is acknowledged on touch down: the control under the finger is washed white and the phone
  gives a short tick. A finger that travels more than 24 px stops being a press, so a scroll never
  fires a button.
- Chrome that a content view would swallow is routed to the overlay first, so a panel drags from its
  whole grip strip instead of the few pixels the page did not cover.
- A window control's box grows to a fingertip but never leaves the room it owns. Each window target
  has a band: its painted rect grown on the side away from the window's content and stopped at the
  window edge it must not cross. The box is fitted inside that band, and where the band stopped it
  short the box slides back inside the band instead of shrinking, so an edge-anchored control keeps a
  fingertip-sized box anchored inside the window. Two tests hold the two ways this went wrong before
  the review: a tap 15 px past the right edge at title-bar height hits nothing rather than closing
  the window, and a tap just inside the window on the page hits the content slot rather than a glyph
  whose band had grown into it.
- `TouchTargetTest` holds the floor: every control is 48 dp tall and wide (segments of a pill keep
  their own cell but get the full band), no two controls of equal rank overlap, the nearest glyph wins
  inside a pill, the drawn-only top-pill glyph has no invisible box, every window box stays inside its
  band, a taskbar slot exists for each minimised window when a taskbar strip is supplied (and sits
  above every window, so a window cannot swallow it), and the exact points this script taps are held
  in a test so a failed step is about the device rather than about stale coordinates.
- A drag moves the window or panel it started on, not whichever one happened to be focused, and it
  starts from the scene rather than the drawn scene so a head turn cannot be mistaken for a drag.
- The taskbar is reserved room: the desktop's floor is the strip's top edge, so no window can be
  dragged across it, and its slots sit on a layer above every window.
- The page inside a window is placed from the painted scene, so a head turn moves the page with its
  frame. Placing it from the model left the page on the glass while the frame turned away, and the
  turn capture is what showed it.

| Path | How it is exercised | Evidence in the artifact |
| --- | --- | --- |
| A press is shown before the finger lifts | hold the palm button down, capture while held | `press-feedback.png`, `logs/press-feedback.txt` |
| A window control answers at the edge of its 48 dp box | tap 23 px under the EXPAND glyph's centre | `target-window-glyph-edge.png`, `logs/target-glyph-edge.txt` |
| A window drags from its whole grip band | start the drag 21 px under the painted grip | `grip-dragged.png`, `logs/touch-grip.txt` |
| A window drags by its title bar | start the drag on the title bar, off its middle | `titlebar-dragged.png`, `logs/touch-titlebar.txt` |
| The close button closes the window | tap the title bar's close button | `close-after.png`, `logs/window-close.txt` |
| A page scrolls inside its window, the window does not move | swipe in the middle of the page | `scroll-after.png`, `logs/page-scroll.txt`, `logs/scroll-rect-*.txt` |
| The taskbar lists every window and brings one forward | tap the first slot, which belongs to the window behind | `taskbar.png`, `taskbar-raised.png`, `logs/taskbar.txt` |
| The strip lists windows in stacking order, with the focused slot plated | two web windows and one clip, no labels | `taskbar.png`, `taskbar-411dp.png` |
| The strip's glyphs read on a 411 dp phone | the same scene on a 1080x1920 frame at density 420 | `taskbar-411dp.png`, `logs/launch-taskbar-phone.txt` |
| An expanded window stands in the room when the head turns | expand the window, then turn the head ten degrees | `windowturn.png`, `windowturn-turned.png`, `logs/windowturn.txt`, `logs/windowturn-turned.txt` |
| The older panel path still resizes from its corner | drag the panel's corner bracket | `corner-resized.png`, `logs/touch-corner.txt` |

Not covered, and not claimed: hand tracking, the palm button following a hand, and camera
passthrough on a real phone. See `docs/LIMITS.md`.

## Panel content: what a panel says and what it can do

`scripts/capture-panels.sh` holds the panel-content steps and prints one `CHECK ok` or
`CHECK missing` line per path into `logs/panel-checks.txt`, so a reader sees which of these the run
actually produced instead of inferring it from a picture. A check that cannot be produced stays
missing; it is never rounded up to a pass.

- The loading state is produced by a server that never answers, and `logs/web-loading-route.txt`
  records which route held the page. A page that finished is never counted as loading.
- The page scrolls, and both the view and the page say so: `page scroll y=` from the view and
  `web metric y=.. scale=..` from the page itself.
- The tab strip and the control bar are drawn and hit from the same numbers (core/WindowStrips.kt),
  with unit tests in `:core:test` for the geometry, and CI taps them on the window scenes.
## Update: rooms, camera path and anchoring

- Camera work runs on its own thread. Analysis frames are sampled straight out of the camera plane
  into the 96x170 backdrop, so no full-size bitmap is allocated per frame; the preview is capped at
  720p and the analysis stream at 480p. A frame the backdrop cannot use is dropped, not queued.
- Every run logs `camera bound preview=… analysis=…` and a `camera stats frames=… fps=… dropped=…
  analysisMs=…` line every two seconds, so frame rate is evidence from the log rather than a claim.
- If the camera binds but never delivers a frame, a five second watchdog shows the same Arabic
  notice as a refused permission.
- The environment menu's slot crops go through the same rectilinear row mapping as the room, so a slot
  shows the room the way the room itself is drawn. The crops and the label fitting came from feat/look;
  this branch only changed how the panorama inside them is sampled.
- Rooms are drawn through a rectilinear row mapping (`core/…/Equirect.kt`, covered by unit tests),
  which removes the squash toward the top and bottom of the frame.
- A panel's real content now follows the turned frame: the page is placed from the scene the painter
  drew, so turning the head moves the frame and the page together. The head turn is low-passed so
  sensor noise does not shake the room.

| Path | How it is exercised | Evidence in the artifact |
| --- | --- | --- |
| Camera frames arrive and keep arriving | plain `am start`, no extras, 16 seconds | `camera-live.png`, `logs/camera.txt` |
| Camera frame rate and cost | the `camera stats` lines | `logs/camera.txt` |
| Palm button over live passthrough | two taps at (150, 690) | `camera-palm-closed.png`, `camera-palm-reopened.png`, `logs/camera-palm.txt` |
| All ten environment slots | the menu is opened and each slot tapped in turn | `room-menu.png`, `room-slot-0.png` … `room-slot-9.png`, `logs/env-slots.txt` |
| A panel stays in the room as the head turns | `--es yaw 0/10/-10/30` with a real page open | `anchor-yaw-0.png` … `anchor-yaw-30.png`, `logs/anchor.txt`, `logs/anchor-check.txt` |

| A window stands in the room | `--es scene windows --es yaw 0/15/-15` with a real page inside | `window-tilt-0.png`, `window-tilt-15.png`, `window-tilt--15.png`, `logs/window-tilt.txt`, `logs/window-tilt-check.txt` |
| The page leans with its window | the check below, on the same run | `logs/window-tilt-check.txt` |

The window check fails the run unless the scene turned, the window moved with the room, the page was
placed on the content rect its chrome carved, and every corner of that content rect projects inside
the window's own quad. The projection in the check is written again in Python rather than called
from the app, so a bug in the app's projection cannot agree with itself.

The anchoring step is checked, not just captured: `logs/anchor-check.txt` fails the run when the
scene did not turn to the requested angle, or when the page is not four pixels inside the frame the
room moved. `--es yaw <degrees>` is a capture aid; the live app always follows the rotation sensor,
and the sensor is left unregistered while a fixed turn is set (it pulled the room back to the real
azimuth within a second and emptied the check of meaning).

The camera's bound sizes are in `logs/camera.txt` on every run. The preview asks for 1080p through a
ResolutionSelector and falls back downward; a target size set the older way was ignored and the
preview bound at 640x480, which is soft once it fills the frame.

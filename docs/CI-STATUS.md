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
| An installed app inside a panel | scene `apppanel`; records the platform's refusal | `app-panel.png`, `logs/app-panel.txt` |

## Update: touch, for a phone held in the hand

The interface was drawn for gaze and hand tracking, so its controls were thinner than a fingertip: an
action pill is 30 reference pixels tall, which is 21 dp on a 411 dp phone. Nothing painted changed.
Every control now gets a hit box grown around the pixels it is drawn on until it is at least 48 dp
across, and the box that wins a touch is the highest-priority one, then the one nearest the finger
(`core/src/main/kotlin/ar/instinct/core/Touch.kt`, held by `TouchTargetTest`).

- The touch layer is one map of targets built from the scene, so the overlay, the activity and the
  unit tests all agree on where a control is. `TouchTargetTest` checks that every control is 48 dp
  tall and wide (segments of a pill keep their own cell but get the full band), that no two controls
  of equal rank overlap, that the glyph nearest the finger wins inside a pill, and that the drawn-only
  top-pill glyph has no invisible box that could steal a neighbouring tap.
- A press is acknowledged on touch down: the control under the finger is washed white and the phone
  gives a short tick. A finger that travels more than 24 px stops being a press, so a scroll never
  fires a button.
- The grip and the corner bracket were mostly underneath the page, which swallowed them. The activity
  now hands a touch that lands on panel chrome straight to the overlay before any content view can
  take it, so a panel drags and resizes from the whole 48 dp band instead of the few pixels the page
  did not cover.
- A drag moves the panel it started on. It used to grab whichever panel happened to be focused.
- The grip lights up while it is held. A scrub of the media bar no longer counts as a geometry change,
  so dragging the bar cannot save the panel's rectangle as if it had been moved.

| Path | How it is exercised | Evidence in the artifact |
| --- | --- | --- |
| A press is shown before the finger lifts | hold the palm button down, capture while held | `press-feedback.png`, `logs/press-feedback.txt` |
| A control answers at the edge of its 48 dp box | tap 23 px under the فتح لوحة pill's centre | `target-open-panel-edge.png`, `logs/target-pill-edge.txt` |
| A panel drags from its whole grip band | start the drag 23 px under the painted grip | `grip-dragged.png`, `logs/touch-grip.txt` |
| A panel resizes from a corner grip under the page | start the drag inside the page's rectangle | `corner-resized.png`, `logs/touch-corner.txt` |
| A page scrolls inside its panel, the panel does not move | swipe in the middle of the page | `scroll-after.png`, `logs/page-scroll.txt`, `logs/scroll-rect-*.txt` |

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

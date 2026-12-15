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

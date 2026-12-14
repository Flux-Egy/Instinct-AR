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

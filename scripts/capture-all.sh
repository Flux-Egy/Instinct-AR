#!/usr/bin/env bash
# Runs every capture script on the CI emulator, in the order that puts the window strip and control
# steps first, and fails if any of them failed.
#
# It exists as one file because the emulator action runs each line of its inline script in a separate
# shell: a `failed=0` on one line and `exit $failed` on another are two different shells, so the
# failure never survived to the end and a red capture step passed as a green run. One script, one
# shell, one exit code.
set -uo pipefail

failed=0
bash scripts/capture-windows.sh || failed=1
bash scripts/capture-scenes.sh || failed=1
bash scripts/release-check.sh || failed=1

if [ "$failed" -ne 0 ]; then
  echo "at least one capture script failed: the evidence above is everything that did happen" >&2
  exit 1
fi
echo "every capture script finished and every check in them held"
exit 0

#!/usr/bin/env bash
# Checked capture helpers, sourced by every script in this directory.
#
# A capture step that can pass while tapping nothing is worse than no step: it spends a run and buys
# false confidence. So nothing here swallows a failure. A tap with no numbers, a tap adb refuses, a
# tap that never reaches the view, a screenshot that came back empty or truncated, and a step whose
# expected log line never appeared all fail the run, loudly, with the reason on stderr.
#
# The touch log is the proof an input arrived: OverlayView logs `DOWN <x>,<y> target=<id>` for every
# press it receives, so a tap that says it happened has a line to match, and a tap that missed has
# none.

# tap <x> <y>
tap() {
  case "${1:-}" in '' | *[!0-9]*) echo "tap needs two whole numbers, got '${1:-}' '${2:-}'" >&2; exit 1 ;; esac
  case "${2:-}" in '' | *[!0-9]*) echo "tap needs two whole numbers, got '${1:-}' '${2:-}'" >&2; exit 1 ;; esac
  inject_gap
  adb shell input tap "$1" "$2" || { echo "adb refused the tap at $1,$2" >&2; exit 1; }
  # The emulator does drop a synthetic tap now and then: the same press at the same point, with the app
  # running and nothing on top of it, produces no touch line at all. One re-issue is allowed and it is
  # written down; if the second press is lost too, the step fails.
  if ! confirm_input "$1" "$2" "tap"; then
    relaunch_if_dead || true
    echo "re-issuing the tap at $1,$2 once: the first press left no touch line" >&2
    adb shell input tap "$1" "$2" || { echo "adb refused the second tap at $1,$2" >&2; exit 1; }
    confirm_input "$1" "$2" "tap (second attempt)" || exit 1
  fi
}

# swipe_free <x1> <y1> <x2> <y2> [ms] -- a gesture the overlay handles but that need not start on a
# target, such as a page swipe across the launcher's empty space. The press still has to arrive.
swipe_free() {
  for v in "${1:-}" "${2:-}" "${3:-}" "${4:-}"; do
    case "$v" in '' | *[!0-9]*) echo "swipe_free needs four whole numbers" >&2; exit 1 ;; esac
  done
  adb shell input swipe "$1" "$2" "$3" "$4" "${5:-400}" || { echo "adb refused the swipe from $1,$2" >&2; exit 1; }
  local attempt
  for attempt in 1 2 3 4 5 6; do
    if adb logcat -d -s InstinctTouch 2>/dev/null | grep -q "DOWN ${1},${2} "; then return 0; fi
    sleep 0.5
  done
  echo "the swipe from $1,$2 never reached the overlay" >&2
  exit 1
}

# tap_raw <x> <y> -- a tap on a real Android view that sits over the overlay (a page, a video surface).
# OverlayView never sees it, so its proof is the app's own log line, which the step asserts separately.
tap_raw() {
  case "${1:-}" in '' | *[!0-9]*) echo "tap_raw needs two whole numbers, got '${1:-}' '${2:-}'" >&2; exit 1 ;; esac
  case "${2:-}" in '' | *[!0-9]*) echo "tap_raw needs two whole numbers, got '${1:-}' '${2:-}'" >&2; exit 1 ;; esac
  # No target check here on purpose: a press meant for a real view may be logged by that view rather
  # than by the overlay. It still gets one recorded re-issue when the press leaves no trace at all,
  # because a lost synthetic press looks exactly like a press nothing wanted.
  local before after
  before=$(adb logcat -d -s InstinctTouch 2>/dev/null | grep -c "DOWN ${1},${2} " || true)
  inject_gap
  adb shell input tap "$1" "$2" || { echo "adb refused the tap at $1,$2" >&2; exit 1; }
  sleep 1
  after=$(adb logcat -d -s InstinctTouch 2>/dev/null | grep -c "DOWN ${1},${2} " || true)
  if [ "${after:-0}" -le "${before:-0}" ]; then
    relaunch_if_dead || true
    {
      echo "== a raw tap at $1,$2 left no touch line; re-issuing it once"
      adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus" | head -1 || true
      echo "pid: $(adb shell pidof ar.instinct.ar 2>/dev/null || echo none)"
    } >> logs/touch-misses.txt 2>&1 || true
    echo "re-issuing the raw tap at $1,$2 once: the first press left no touch line" >&2
    adb shell input tap "$1" "$2" || { echo "adb refused the second tap at $1,$2" >&2; exit 1; }
    sleep 1
  fi
}

# swipe_raw <x1> <y1> <x2> <y2> [duration ms] -- a gesture a content view owns, not the overlay.
swipe_raw() {
  for v in "${1:-}" "${2:-}" "${3:-}" "${4:-}"; do
    case "$v" in '' | *[!0-9]*) echo "swipe_raw needs four whole numbers, got '${1:-} ${2:-} ${3:-} ${4:-}'" >&2; exit 1 ;; esac
  done
  adb shell input swipe "$1" "$2" "$3" "$4" "${5:-400}" || { echo "adb refused the swipe from $1,$2" >&2; exit 1; }
}

# need_empty <file> <what> -- a step that requires something NOT to happen has to check that too.
need_empty() {
  if [ -s "$1" ]; then
    echo "$2: $1 was supposed to stay empty and did not: $(head -3 "$1" | tr '\n' ' ')" >&2
    exit 1
  fi
}

# Waits for the touch log to show a press at this point. Six half seconds is long enough for a press
# that landed to be written down, and short enough that a lost one costs three seconds, not a run.
wait_down() {
  local attempt
  for attempt in 1 2 3 4 5 6; do
    if adb logcat -d -s InstinctTouch 2>/dev/null | grep -q "DOWN ${1},${2} "; then return 0; fi
    sleep 0.5
  done
  return 1
}

# Records what the screen was doing when a press never arrived: a press that reaches nothing is either
# a dropped input or a press the app never had focus for, and the focus line tells those apart.
note_miss() { # what x y
  {
    echo "== the $1 at $2,$3 left no DOWN line"
    adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | head -2 || true
    echo "pid: $(adb shell pidof ar.instinct.ar 2>/dev/null || echo none)"
  } >> logs/touch-misses.txt 2>&1 || true
}

# Synthetic presses arrive faster than this app can take them when it is drawing a camera frame and a
# page at once, and the emulator's input path drops one now and then. Every press waits this long for
# the previous gesture to finish before it is injected, which is the cheapest half of the fix.
INJECT_GAP="${INJECT_GAP:-0.3}"
inject_gap() {
  sleep "$INJECT_GAP"
}

# Is the app process up? A press that reaches nothing is one of three things: a lost input, a press the
# app never had focus for, or an app that is not running at all. Only the last one has an empty pid.
app_alive() {
  [ -n "$(adb shell pidof ar.instinct.ar 2>/dev/null | tr -d '\r')" ]
}

# A script that knows how to launch its scene sets LAST_SCENE and defines launch(). If the process is
# gone when a press is due, the scene is launched once more and the relaunch is written down: a capture
# cannot say anything about a step whose app is not running, and on this emulator the renderer drops a
# colour buffer now and then and takes the process with it.
relaunch_if_dead() {
  app_alive && return 0
  local scene="${LAST_SCENE:-}"
  if [ -z "$scene" ] || ! declare -F launch >/dev/null; then
    echo "the app process is gone and this script has no scene to launch again" >&2
    return 1
  fi
  {
    echo "== the app process was gone before a press; relaunching scene '$scene' once"
    adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus" | head -1 || true
  } >> logs/app-relaunches.txt 2>&1 || true
  echo "the app process was gone; relaunching scene '$scene' once" >&2
  launch "$scene"
  app_alive
}

# tapxy <x,y> -- coordinates read back out of the app's own log, never typed from a comment.
tapxy() {
  case "${1:-}" in
    [0-9]*,[0-9]*) ;;
    *) echo "no tap coordinates were read from the log (got '${1:-}')" >&2; exit 1 ;;
  esac
  tap "${1%,*}" "${1#*,}"
}

# swipe <x1> <y1> <x2> <y2> [duration ms]
swipe() {
  for v in "${1:-}" "${2:-}" "${3:-}" "${4:-}"; do
    case "$v" in '' | *[!0-9]*) echo "swipe needs four whole numbers, got '${1:-} ${2:-} ${3:-} ${4:-}'" >&2; exit 1 ;; esac
  done
  inject_gap
  adb shell input swipe "$1" "$2" "$3" "$4" "${5:-400}" || { echo "adb refused the swipe from $1,$2" >&2; exit 1; }
  # A dropped synthetic gesture is re-issued once and written down, the same as a dropped tap: the
  # emulator loses one now and then with the app in front and nothing over it, and the second press
  # lands. If the second is lost too, the step fails.
  if ! confirm_input "$1" "$2" "swipe"; then
    relaunch_if_dead || true
    echo "re-issuing the swipe from $1,$2 once: the first gesture left no touch line" >&2
    adb shell input swipe "$1" "$2" "$3" "$4" "${5:-400}" || { echo "adb refused the second swipe from $1,$2" >&2; exit 1; }
    confirm_input "$1" "$2" "swipe (second attempt)" || exit 1
  fi
}

# The press has to show up in the app's touch log, and it has to land on something. `target=none` is a
# press on nothing: the scene was not in the state the step assumed, and the screenshot that follows
# would be read as a pass. A step that means to press empty space uses tap_free.
confirm_input() {
  local x="$1" y="$2" what="$3"
  local attempt line
  for attempt in 1 2 3 4 5 6; do
    line=$(adb logcat -d -s InstinctTouch 2>/dev/null | grep -F "DOWN ${x},${y} " | tail -1)
    case "$line" in
      "") sleep 0.5 ;;
      *"target=none"*)
        echo "the ${what} at ${x},${y} landed on nothing: '${line#*: }' -- the scene is not in the state the step assumes" >&2
        exit 1 ;;
      *) return 0 ;;
    esac
  done
  echo "the ${what} at ${x},${y} never reached the view: no DOWN line in the touch log" >&2
  note_miss "$what" "$x" "$y"
  return 1
}

# tap_free <x> <y> -- a press that is meant to land on empty space (a tap away to dismiss something).
tap_free() {
  case "${1:-}" in '' | *[!0-9]*) echo "tap_free needs two whole numbers" >&2; exit 1 ;; esac
  case "${2:-}" in '' | *[!0-9]*) echo "tap_free needs two whole numbers" >&2; exit 1 ;; esac
  inject_gap
  adb shell input tap "$1" "$2" || { echo "adb refused the tap at $1,$2" >&2; exit 1; }
  wait_down "$1" "$2" && return 0
  relaunch_if_dead || true
  echo "re-issuing the tap at $1,$2 once: the first press left no touch line" >&2
  adb shell input tap "$1" "$2" || { echo "adb refused the second tap at $1,$2" >&2; exit 1; }
  wait_down "$1" "$2" && return 0
  echo "the tap at $1,$2 never reached the view" >&2
  note_miss tap "$1" "$2"
  exit 1
}

# key <code> -- a hardware key, checked: the key is part of the step's evidence.
key() {
  case "${1:-}" in '' | *[!0-9]*) echo "key needs a keycode, got '${1:-}'" >&2; exit 1 ;; esac
  adb shell input keyevent "$1" || { echo "adb refused keyevent $1" >&2; exit 1; }
}

# hold <down|up> <x> <y> -- one half of a long press, so a capture can be taken while it is held.
hold() {
  case "${1:-}" in down|up) ;; *) echo "hold needs down or up, got '${1:-}'" >&2; exit 1 ;; esac
  case "${3:-}" in '' | *[!0-9]*) echo "hold needs two whole numbers, got '${2:-}' '${3:-}'" >&2; exit 1 ;; esac
  inject_gap
  adb shell input motionevent "$(echo "$1" | tr 'a-z' 'A-Z')" "$2" "$3" || { echo "adb refused the motionevent $1 at $2,$3" >&2; exit 1; }
  if [ "$1" = down ]; then
    wait_down "$2" "$3" && return 0
    echo "re-issuing the press at $2,$3 once: the first press left no touch line" >&2
    adb shell input motionevent DOWN "$2" "$3" || { echo "adb refused the second press at $2,$3" >&2; exit 1; }
    wait_down "$2" "$3" && return 0
    echo "the press at $2,$3 never reached the view" >&2
    note_miss press "$2" "$3"
    exit 1
  fi
}

# shot <name> -- a capture that is empty or a sliver of a PNG is a failed capture, not evidence.
shot() {
  local name="$1"
  adb exec-out screencap -p > "screenshots/$name.png" || { echo "screencap failed for $name" >&2; exit 1; }
  local size
  size=$(wc -c < "screenshots/$name.png" 2>/dev/null || echo 0)
  if [ "$size" -lt 2000 ]; then
    echo "screenshots/$name.png is ${size} bytes: the capture did not happen" >&2
    exit 1
  fi
}

# need_nonempty <file> <what> -- the step wrote this file from a filtered log; an empty file means the
# line it filters for never happened.
need_nonempty() {
  local file="$1" what="$2"
  if [ ! -s "$file" ]; then
    echo "$what: $file is empty, so the line this step proves never appeared" >&2
    exit 1
  fi
}

# need <file> <pattern> <what> -- the step exists to prove this line; without it the step failed.
need() {
  local file="$1" pattern="$2" what="$3"
  if [ ! -s "$file" ]; then
    echo "$what: $file is missing or empty" >&2
    exit 1
  fi
  if ! grep -q -- "$pattern" "$file"; then
    echo "$what: $file has no '$pattern'" >&2
    exit 1
  fi
}

# need_not <file> <pattern> <what> -- the same, for a line that must not appear.
need_not() {
  local file="$1" pattern="$2" what="$3"
  if grep -q -- "$pattern" "$file" 2>/dev/null; then
    echo "$what: $file still has '$pattern'" >&2
    exit 1
  fi
}

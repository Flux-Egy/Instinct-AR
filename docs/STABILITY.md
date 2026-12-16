# Stability and speed

Every run measures the app on the CI emulator and fails when a number moves past its budget. The
numbers below are from that emulator (swiftshader software rendering, one virtual core), so they are
comparable to each other and not to a phone. A phone number needs a phone.

The gate is `scripts/stability-check.sh`. It runs on the same emulator and the same debug build as the
scene captures, after them and before the signed stable build is checked.

## What is measured

| Measurement | How | Budget |
| --- | --- | --- |
| Cold start | `am start -W` three times from a force-stopped process, median of `TotalTime` | baseline times 1.4 plus 300 ms |
| Frame budget, room | launcher over an environment panorama, six swipes, then `dumpsys gfxinfo` | baseline times 1.5 plus 30 ms at the 90th percentile |
| Frame budget, panel | window opened, dragged, resized and closed, measured from after its page loads, then `dumpsys gfxinfo` | same |
| Memory | `dumpsys meminfo` at the first and sixth open and close round | +12000 kB |
| Background | video panel playing, home, then back to the app | the clip pauses and resumes, the process never restarts |
| Low memory | `am send-trim-memory` RUNNING_LOW then COMPLETE, then keep using the interface | the trim is handled, the process stays up |
| Frame resize | `wm size` changed under a running app | the process stays up, the interface redraws |
| Crash | crash buffer, `run-as` crash file, `logcat -b events` for `am_anr` | nothing in any of them |
| Strict mode | debug builds report main-thread disk work and leaked registrations to logcat | no main-thread disk writes |

## Absolute numbers and relative numbers

Two different things are being written down, and they must not be confused.

- **Absolute, for a phone:** none yet. Every number below comes from software rendering on a shared
  virtual device. It is not a phone number and nothing in the app may be described from it.
- **Recorded baseline, for the gate:** `scripts/stability-baseline.env` holds cold start, janky
  percentage and 90th and 95th percentiles for both scenarios, measured on this emulator. The gated
  number is the 90th percentile; the 95th is printed beside it and not gated, because on about a
  hundred frames it is decided by five or six frames and two of those are a page's first paint after
  a resize. The same build measured a panel p95 of 200 ms on run 49656958239 and 350 ms on run
  49684281626 while its p90 moved from 85 ms to 81 ms.
  The gate fails when a run moves past that baseline by more than its tolerance (cold start times
  1.4 plus 300 ms, 90th percentile times 1.5 plus 30 ms). The janky percentage is recorded but not
  gated: on software rendering nearly every frame is over 16 ms, so the number sits near 90 % and
  its spread between two runs of the same code was eight points, wider than anything it would need
  to detect. A tripwire inside its own noise teaches everyone to ignore the gate. Updating the file is
  a deliberate act that needs a run id and an explanation in the same commit, and no tolerance is
  ever widened to make a red run green.
- **Absolute, and it stays absolute:** memory growth, because it is a delta measured inside one run
  between two identical states, so the device's baseline does not enter into it.

An absolute frame budget on swiftshader would fail every branch forever, and the only way to make it
pass would be to widen it until it caught nothing. A relative gate keeps its teeth: the frame numbers
the same gate measured before the fixes (97.26 % janky, 500 ms 95th percentile) fail the tolerances
above. Cold start is the one tolerance that is deliberately wide, because launch time on a shared
runner moves with whatever else the runner is doing: the pre-fix 1698 ms would have passed its
1881 ms limit, so cold start is reported as a number rather than trusted as a tripwire. It still
improved by a third, and the improvement is the reason it is written down.

## What the first measured run said

The gate was added before the fixes, so the run that introduced it is the "before" column.

Run 49513614370 is the before column: branch head `3b6d4ce`, the gate itself, no fixes. Its own
summary lines were parsed by a first version of the script that read the wrong number, so these
values are re-derived from the raw `dumpsys` logs that run uploaded.

The after column is run 49514221642 on `d55fa46`, the same gate on the same emulator.

| Measurement | Before (3b6d4ce) | After (d55fa46) |
| --- | --- | --- |
| Cold start median | 1698 ms (1695, 1825, 1698) | 1129 ms (991, 1387, 1129) |
| Room janky frames | 100 % of 6 frames, 95th percentile 81 ms | 83.33 % of 6 frames, 95th percentile 32 ms |
| Panel janky frames | 97.26 % of 73 frames, 95th percentile 500 ms | 82.28 % of 158 frames, 95th percentile 200 ms |
| Memory, round 1 to round 6 | +38 824 kB (97 176 to 136 000 kB, native heap 26 856 to 56 324 kB) | -3 055 kB (98 180 to 97 621 kB) |
| Main-thread disk writes | not measured (StrictMode arrived with the fixes) | 0 (9 disk reads, first-use asset and preference loads) |
| Clip paused on background | no, it kept playing | yes, and resumed on return |
| Trim-memory request answered | no, nothing handled it | yes |
| Frames drawn in the panel scenario | 73 | 158 |

Read the last line with the janky percentage: the same gestures now produce twice as many frames, so
more of the work finishes inside the frame instead of being skipped. Cold start is a third faster,
the panel path's 95th percentile fell from 500 ms to 200 ms, and the process no longer grows across
six open and close rounds. The after column is the recorded baseline, and the before column fails the
tolerances, so a regression of the size that was just fixed turns the run red.

What is still janky is the emulator: software rendering of a live WebView inside a panel leaves most
frames over the 16 ms line, and that is a property of the virtual device, not of a phone with a GPU.

The panel numbers are the ones to watch. A 95th percentile of 500 ms on the panel path, with 97 % of
frames janky, is the app doing work on the main thread that it should not: that path converted a full
camera frame on the main thread, and the room scene decoded a panorama on every frame.

## What was wrong, and what changed

Each of these was found by reading the draw and camera paths, and each is measurable in the table
above.

1. **A 360 panorama was decoded from assets on every frame.** The painter adapter that owns the
   decoded-image cache was built inside `onDraw`, so its cache was empty every frame, and every draw
   with an environment selected decoded a 100-300 kB JPEG. The adapter is now one object for the life
   of the view and only the canvas is attached per frame.
2. **Camera frames were converted on the main thread, at full resolution, into a new bitmap per
   frame.** The backdrop is a 96x170 blur, so the frame is now requested at a small resolution, copied
   into one reused bitmap, and converted on a background thread. `ImageProxy.toBitmap()` allocated a
   new bitmap thirty times a second.
3. **The blur allocated its buffers per frame and summed the window per pixel.** The buffers are now
   allocated once and the blur runs with a running sum, so the cost no longer depends on the radius.
4. **The frosted backdrop was written into the bitmap the renderer was reading.** Two output bitmaps
   are now swapped per update.
5. **The icon cache was a plain `HashMap` read from the draw and written from a warming thread.**
   That can corrupt the map and hang the draw. It is a `ConcurrentHashMap` now, with one warming
   thread instead of a raw thread per picker open.
6. **The sensor asked for a redraw and re-placed panel content fifty times a second even when the
   phone was still,** allocating three arrays per event. The arrays are reused and content is only
   re-placed when the yaw actually moved.
7. **The video clip was copied into the cache on the main thread every time a video panel opened.**
   The clip is stored uncompressed in the APK and played from there.
8. **A clip kept playing, and a page kept running scripts, after the app left the screen.** Both pause
   on `onPause` and resume only if they were running.
9. **Nothing answered a trim-memory request,** and a web page kept one back-stack entry per page it
   had shown. Icons, panoramas, the backdrop and (when the app is not on screen) the page are now
   dropped on request, and the back stack is cleared when a panel closes.
10. **A failed panorama or camera frame was silent.** Both now log what was skipped.

## What this gate cannot prove

- Frame numbers come from software rendering on a virtual device. A phone with a real GPU will be
  faster; the gate catches regressions, not absolute quality.
- There is no depth sensor, no hand tracking and no heat measurement. See `docs/LIMITS.md`.
- Battery and thermal behaviour need a real device over time.

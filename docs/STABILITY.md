# Stability and speed

Every run measures the app on the CI emulator and fails when a number moves past its budget. The
numbers below are from that emulator (swiftshader software rendering, one virtual core), so they are
comparable to each other and not to a phone. A phone number needs a phone.

The gate is `scripts/stability-check.sh`. It runs on the same emulator and the same debug build as the
scene captures, after them and before the signed stable build is checked.

## What is measured

| Measurement | How | Budget |
| --- | --- | --- |
| Cold start | `am start -W` three times from a force-stopped process, median of `TotalTime` | 6000 ms |
| Frame budget, room | launcher over an environment panorama, six swipes, then `dumpsys gfxinfo` | 55 % janky, 95th percentile 60 ms |
| Frame budget, panel | panel opened, dragged, resized and closed, then `dumpsys gfxinfo` | same |
| Memory | `dumpsys meminfo` before and after six open and close rounds | +12000 kB |
| Background | video panel playing, home, then back to the app | the clip pauses and resumes, the process never restarts |
| Low memory | `am send-trim-memory` RUNNING_LOW then COMPLETE, then keep using the interface | the trim is handled, the process stays up |
| Frame resize | `wm size` changed under a running app | the process stays up, the interface redraws |
| Crash | crash buffer, `run-as` crash file, `logcat -b events` for `am_anr` | nothing in any of them |
| Strict mode | debug builds report main-thread disk work and leaked registrations to logcat | no main-thread disk writes |

## What the first measured run said

The gate was added before the fixes, so the run that introduced it is the "before" column.

Run 49513614370 is the before column: branch head `3b6d4ce`, the gate itself, no fixes. Its own
summary lines were parsed by a first version of the script that read the wrong number, so these
values are re-derived from the raw `dumpsys` logs that run uploaded.

| Measurement | Before (3b6d4ce) | After |
| --- | --- | --- |
| Cold start median | 1698 ms (1695, 1825, 1698) | _pending_ |
| Room janky frames | 100 % of 6 frames, 95th percentile 81 ms | _pending_ |
| Panel janky frames | 97.26 % of 73 frames, 95th percentile 500 ms | _pending_ |
| Memory, round 1 to round 6 | +38 824 kB (97 176 to 136 000 kB, native heap 26 856 to 56 324 kB) | _pending_ |
| Main-thread disk writes | not measured (StrictMode arrived with the fixes) | _pending_ |
| Clip paused on background | no, it kept playing | _pending_ |
| Trim-memory request answered | no, nothing handled it | _pending_ |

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

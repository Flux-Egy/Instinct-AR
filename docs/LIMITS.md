# Limits

These are limits of the hardware and of the reference material. They must stay written down rather
than hidden, and no UI text, commit message or report may claim otherwise.

## Hardware

- One rear camera and no depth sensor: no room mesh, no occlusion of panels behind real objects, no
  positional anchoring that depends on depth. Rotation-only anchoring is what is available.
- Inside a closed phone-holder viewer the rear camera is often blocked. If passthrough is
  unavailable, hand tracking is unavailable too. The app must say so in plain Arabic and fall back
  to gaze plus gamepad.
- Long passthrough sessions heat the phone and throttle the device.
- Lens size sets the field of view; a small lens cannot be corrected in software.

## Evidence

- Every hand demonstration in the reference is a single full-frame view. Hands tracked while the
  phone is inside a viewer is UNKNOWN, not proven.
- The result of a completed dwell is never shown. The fire moment is INFERRED.
- No controller, voice search, typing, QR scan or gameplay input is ever shown working.
- Whether third-party sites are playable is UNKNOWN; only their pages are seen.
- Latency, frame rate and heat are never measured in the reference.

## What a green run proves

A green run means the steps in `scripts/capture-scenes.sh`, `scripts/capture-windows.sh`,
`scripts/capture-panels.sh` and `scripts/release-check.sh` did what they say, on an emulator. It does
not mean every control was tested.

- A step proves only the thing it asserts. Every input is checked at the moment it is sent: the
  coordinates have to be numbers, adb has to accept the tap, and the press has to show up in the
  touch log on a target. Where a control has a log line of its own, the step also requires that line,
  and a step that filters a log into a file requires the file to be non-empty. Everything outside
  those checks is unproven, however the screenshot looks.
- Controls with no step are not covered by the run at all. There is no sweep of the interface: the
  list of steps in those four files is the whole list of what has been tried.
- Taps that a real Android view owns (a page inside a window, the video surface, the app picker
  dialog) are sent with the `_raw` helpers. The overlay never sees them, so the touch log cannot
  prove them; their only evidence is the line the app itself logs, and where there is no such line
  the step is not proof of anything.
- A green run is a run of the debug build on an emulator, plus one launch of the signed stable
  build. It is not a device test: a real phone, a real finger, real camera frames and a real viewer
  are outside it. See Hardware above.
- The captures are still images. Motion, animation smoothness, latency and frame rate are not
  measured anywhere, and a picture of a control that looks right says nothing about how it feels.
## Rooms

- Nine of the ten environment slots are equirectangular panoramas (CC0, Poly Haven, listed in
  ASSET-CREDITS.md). They are not the reference's rooms and nothing in them was captured from a
  phone. The tenth slot, الغرفة, is the phone's own rear camera.
- The panoramas are shown through a rectilinear row mapping (see `Equirect`), so a room is not
  stretched toward the top and bottom of the frame. The mapping is done per frame in strips; the
  horizontal edges of the window are still sampled linearly, which is a small stretch at the sides.
- The environment menu shows a crop of each room so the slots can be told apart. الغرفة keeps a
  glyph because the live camera has no still to show.
- A panel is anchored by rotation only: it turns with the head at 1.45 times the room's own rate, so
  it reads as nearer than the wall behind it. There is no depth sensor, so walking toward a panel
  changes neither its size nor its place.

## How a window stands in the room

- A window is turned 12 degrees away from the viewer about its own centre, with the eye 1.9 window
  widths away (`Spec.WINDOW_TILT_DEG`, `Projection`). The near edge reads about 6 percent taller than
  the far one. Twenty degrees would be closer to the clips but bends a line of text visibly on a
  6-inch screen, so 12 is the largest angle that keeps text straight at arm's length.
- The turn is a homography over the window's plane, not a 3D scene: there is no depth, so a window
  does not change size when the phone moves closer, and two windows never occlude each other by depth.
- The desktop preview cannot draw a perspective (Java2D's transform is affine), so the preview shows
  windows flat. The tilt is only visible in device captures.
- The chrome of a window leans; the content inside it does not. The real page or clip view is placed
  on the flat content rectangle, inset far enough that it stays inside the leaning frame, and the view
  is given the same rotation (rotationY -12, camera distance equal to the projection's eye distance,
  read back from the view 1.2 seconds later and still set). The pixels stay square anyway, for a page
  and for a clip alike, so this is not a WebView limit: something between the view transform and the
  screen drops it. Until that is found, a turned window is a leaning frame with a flat content area
  inside it, and no capture or report may call the content leaning.
- What would fix it, if it is ever worth the cost: draw the content into a texture and paint it through
  the same homography as the chrome. That trades the view's own input handling for a correct skew, so
  it is not a change to make quietly.

## What the camera actually costs

- The picture the viewer sees is the camera's Preview stream. The backdrop behind frosted glass is a
  second, tiny stream of our own: 96x170, sampled straight out of the RGBA plane, blurred, and
  painted. Neither the frame rate of the preview nor of the analysis is guessed at any more; the
  stats line carries both.
- On the emulator's virtual camera (640x480 for each stream) the camera hands over 28 frames a
  second, and that is the ceiling: with the backdrop throttle off the app accepted 27.3 of 27.8.
  One stream alone delivered 30.0, so preview and analysis cost each other about 2 frames a second.
- The cost per accepted frame at 96x170 was 12 ms (sample 1.5, blur 7.3, publish 0.1) and one whole
  overlay draw was 1.9 ms, so the app has room for roughly 80 frames a second of its own work and the
  camera is what limits it. A 48x85 backdrop costs 4.4 ms a frame and looks the same in a capture,
  because the backdrop only ever shows through frosted glass.
- The throttle used to be 66 ms, which accepted every second frame of a 28 fps stream and turned the
  backdrop into a 13 fps picture for no reason but arithmetic. The blur then took 12.6 ms of a 32.2 ms
  frame on a slow emulator host (run 49566594349); with a running sum it takes 0.6 ms and a whole
  frame 5.4 ms (run 49572195351). The interval is 16 ms now, under a 60 fps camera's gap, so a 30 or
  60 fps stream is followed frame for frame.
- On a phone the same arithmetic holds with a better camera: the ceiling is the camera's 30 fps, not
  the sampling or the drawing.

## Panel content

- A web panel shows a real page in a real WebView above the painted frame. The page is inset from
  the panel edges so the drag handle, the corner bracket and the control pill stay on the overlay
  and remain draggable; a drag started inside that inset area reaches the page, not the frame.
- The panel body is only transparent where the page sits. Captures taken before the page paints show
  an empty frame; that is a timing artefact of the capture, not a missing panel.
- A web panel says what it is doing: `جارٍ تحميل الصفحة` while a page loads, and `تعذّر تحميل الصفحة`
  with `إعادة المحاولة` when the main frame cannot be reached. The WebView's own error page is never
  shown as if it were the page. A video panel says `تعذّر تشغيل الفيديو` the same way.
- Seeing that loading state in CI needs a server that holds the request open. The emulator's own
  network cap is not usable for it: `adb emu network speed gsm` answers OK and reports 14400 bits/s,
  and a full Wikipedia article still painted in under two seconds, so a capture taken with the cap on
  showed a finished page. That is a limit of the test rig, not of the app.
- Zoom: pinch and double-tap zoom are enabled, with the platform's own zoom buttons hidden so the
  window chrome stays the only chrome. Neither is proven, and no run claims it: `adb shell input`
  cannot make a two-finger gesture, and two separate taps arrive too far apart to count as a double
  tap. Zoom on a real phone is UNKNOWN until someone tries it. What is proven is scrolling.
- An app inside a window is refused by the platform, not by this app. Android does not let an
  ordinary app start another app's activity on a virtual display: the launch came back as
  `Permission Denial: starting Intent ... with launchDisplayId=2`, which is the rule the AOSP change
  "Further restrict activity launch on virtual displays" introduced. That was measured with a panel
  that did exactly this (runs 49517401455 and 49521864735, capture `app-panel.png` showing the Arabic
  `التطبيق لا يظهر داخل اللوحة` with `افتحه على الشاشة`), and that code is not kept: a control whose
  only possible outcome is a refusal, followed by a second tap to open the app anyway, costs the user
  two taps to reach what one tap already does. If a future platform or a system-signed build allows
  the launch, the window model already has a place for it (`WindowKind.APP`).
- A clip and a page stop when the interface leaves the screen and are picked up again when it comes
  back, so a phone in a pocket is not playing audio nobody can see.

## This environment

- No Android device or emulator with hardware acceleration here, so on-device gates stay open.
- Preview images are produced by the app's own painter but are not device captures.

## Hand tracking and the palm button

- There is no hand tracking. The phone's rear camera has no depth and this project has no on-device
  hand model, so the reference's point, pinch, drag and palm gestures are not implemented as
  gestures. What exists is the pointer and the touch screen.
- The palm button is real and tappable, but it does not follow a palm heel, because there is no palm
  to follow. It holds a fixed place beside the lower left of the frame and opens and closes the
  launcher from there.
- Camera passthrough runs on the emulator's virtual scene camera in CI. That proves the camera path
  starts and keeps running, not that a real room looks right on a real phone.

## Chrome that does not act

- The left glyph in the launcher's top pill (the list) is drawn only. The reference never shows it
  pressed, so nothing was invented for it. The middle glyph opens the environment menu and the right
  glyph opens the list of the user's own apps.
- The خروج action pill leaves the interface. The رتّب قدامي pill opens the app picker and the
  فتح لوحة pill opens a panel; all three act.

## Touch

- Every control is at least 48 dp to a finger, but not everything painted is 48 dp: the action pills
  are 21 dp tall on a 411 dp phone, a window's close button is 24 units across and a panel's control
  pill is 26 dp. The extra room is invisible margin around the control, so the interface can be hit
  without looking exactly at it. What is painted is still the reference's size.
- A window control's fingertip box stops at the edge of the room it owns. Where the painted control
  sits too close to a window edge to give 48 dp without leaking out of the window, the box is a
  fingertip inside the window rather than a bigger box outside it, so the close button answers a
  little further in than it is drawn and never from outside the window.
- A segmented pill (the launcher's top pill, a panel's control pill, a window's floating pill) cannot
  give every glyph a 48 dp square: the glyphs are 30 to 59 px apart. The band around the pill is 48 dp
  tall and its width is split between the glyphs, so the nearest glyph to the finger wins and there is
  no dead strip between two of them.
- The launcher's left top-pill glyph has no hit box at all, because it has no job (see above). A tap
  there does nothing rather than opening the environment menu by accident.
- The taskbar holds eleven slots at the 48 dp fingertip floor. Past that the strip stops taking
  new slots rather than shrinking them below a finger, so with more windows open than that the
  extra ones are reachable only by closing something.
- A window's geometry is remembered across a restart. Its rectangle and the room it stood in are
  written down whenever it moves, opens or closes, and the next launch puts them back with the page
  reloaded. What is not remembered is anything transient: a clip comes back playing rather than
  paused, the tab a page was on is not kept, and neither is how far a page was scrolled.
- Windows have no resize gesture. The desktop architecture gives a window a drag strip, a close
  control and a pill, and nothing that resizes it, so none was invented: a tap on a window's corner
  does what a tap on the window does, which is to bring it forward. Panels still resize from their
  corner bracket.
- A taskbar slot exists in the touch layer for each minimised window, but nothing draws a taskbar
  yet, so no slot is present in the app. The strip is an argument to `Touch.targets`, and the theme
  has no taskbar rectangle to pass it: that value is needed before the slot can appear.
- On a web panel the bottom 24 dp of the page and the bottom-right 24 dp corner belong to the panel,
  not the page: that is where the grip and the corner bracket are. A window's page keeps its whole
  area, because the title bar and the pill sit outside the content rectangle in both chrome styles.
  The middle of a page scrolls normally and never moves its container.
- A video panel's grip and its scrubber each own a band: the grip above the panel's bottom edge, the
  scrubber below it. They do not overlap, so neither one can be hit when the other was meant.

## A press on a window that is not in use

- A page or a clip covers its window's whole content rectangle with a real Android view, so the
  overlay's hit test never sees a finger on it. The first press on such a window raises it and is
  swallowed: it does not also reach the page or the clip under the finger, which is what stops a tap
  meant to bring a window forward from following whatever link was under it. A press on the window
  that is already in use goes straight to the page, so scrolling and scrubbing are unaffected.
- What is checked on the emulator: a press on a window that is not in use raises it; a press on the
  window that is in use reaches its page, as a scroll (the page scrolls and the overlay's touch log
  stays empty) and as a tap on a link (the WebView follows the link, reports the page it landed on,
  and no raise is logged for that press). NOT checked: that a press on a page belonging to a
  background window is swallowed before it reaches a link. That arrangement could not be produced in
  a capture scene, so the rule is implemented but that half stays unproven.

## Dead ends that were closed

- The environment menu used to be a dead end: the only way out was to pick an environment. A tap
  away from the slots now closes it.
- The page arrow beside the action pills was drawn but inert. It now turns to the next page.
- The media bar under a video panel was drawn like a scrubber but could not be dragged. Dragging it
  now seeks the clip.
- Back used to leave the whole app while a panel was open. It now closes the panel first, then the
  environment menu, and only then leaves.
- A catalogue tile with nothing behind it used to swallow the tap. Every tile now either opens
  something or says, in Arabic, that the app is not on this device.

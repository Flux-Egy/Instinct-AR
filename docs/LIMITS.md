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

## Dead ends that were closed

- The environment menu used to be a dead end: the only way out was to pick an environment. A tap
  away from the slots now closes it.
- The page arrow beside the action pills was drawn but inert. It now turns to the next page.
- The media bar under a video panel was drawn like a scrubber but could not be dragged. Dragging it
  now seeks the clip.
- Back used to leave the whole app while a panel was open. It now closes the panel first, then the
  environment menu, and only then leaves.

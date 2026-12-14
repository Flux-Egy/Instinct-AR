# INSTINCT-AR — VISUAL AND INTERACTION SPECIFICATION FROM THE REFERENCE SERIES

Reference set: seven clips, `01.mp4` to `07.mp4`, 576 × 1024, 30 fps, 36 to 60 s each, by @noor.rabieea.
Every claim below carries the clip and timestamp it comes from, in that clip's own timebase.
This document describes what is on screen. It is not a claim that every behaviour shown works on a phone.

Tags used throughout:
- **SHOWN** — visible in the pixels.
- **CAPTIONED** — stated only by the burned-in Arabic captions.
- **INFERRED** — my reading of the pixels, not directly resolvable at the sampled frame rate.
- **UNKNOWN** — the clips do not settle it.

Measurements are read off the 576 × 1024 frames and given as fractions of frame width (W) or height (H), with a pixel figure in brackets. Treat them as ±3 px. They are proportions to reproduce, not absolute dp values.

---

## 1. THE FRAME AND HOW THE UI SITS IN IT

1.1 The view is vertical, 9:16, and the whole interface lives inside it. There is no status bar, no navigation bar, no app bar and no title anywhere. SHOWN in all seven clips.

1.2 Everything floats over the live room image. Panels, launcher icons, pills and HUD sit on top of the camera picture with no full-screen background of their own. SHOWN 01 00:00-00:02, 03 00:05-00:10, 07 00:19-00:35.

1.3 Two interface layers are distinguishable and should stay separate in the build:
- **Chrome**: the small dark translucent pills, bars, brackets and buttons that belong to a panel or to the launcher.
- **Content**: the rounded rectangle a panel shows, which is a video, a web page, a game or a file.

1.4 Chrome never fills the frame. The largest chrome element in any clip is the control pill, about 0.36 W (205 px) wide. SHOWN 01 00:22-00:41.

---

## 2. VISUAL SYSTEM

### 2.1 Palette

| Role | Value read from frames | Where |
|---|---|---|
| Chrome fill | near-black, roughly #141416 at 55-70% opacity, blurred backdrop | control pill, launcher top pill, launcher buttons, palm button, HUD hint panel |
| Chrome glyph | #FFFFFF at 85-100% | all icons and labels on chrome |
| Content surface | white #FFFFFF (web pages), or the video's own colours | 03 00:12, 06 00:00-00:05 |
| Active accent | strong blue, roughly #2F7BFF | the media bar under a panel while it is grabbed or gazed: 01 00:36-00:37, 02 00:21-00:23 |
| Idle bar | #FFFFFF | the same bar when idle: 01 00:37.25 |
| Grab tint | pink, roughly #FF8FA3 at 60% | the handle bar while pinched: 07 00:04.00-00:04.75 |
| Destructive | red, roughly #FF3B30 | the close X in every control pill |
| Selection ring | #FFFFFF, 2 px | the ringed environment thumbnail: 03 00:34 |

### 2.2 Shape

- Panels: rounded rectangle, radius about 0.02 W (12 px), no drop shadow visible, a hairline light edge on white content. SHOWN 03 00:12, 06 00:00.
- Pills: fully rounded ends (radius = half the height). Every chrome bar in every clip.
- Icons in the launcher: perfect circles. SHOWN 03 00:06.
- Corner bracket: an L of two 2 px white strokes, arms about 0.045 W (26 px), sitting just outside the panel's bottom-right corner. SHOWN 03 00:00, 03 00:15, 07 00:05.75.

### 2.3 Curvature

Wide panels are drawn curved: the left and right edges bow outward and the top and bottom edges bow slightly, like a screen wrapped around the viewer. SHOWN 03 00:01-00:04, 03 00:12, 06 00:13-00:22. The caption at 03 00:12-00:13 names it (a curve was added). Portrait panels in 01 and 06 look flat. INFERRED rule: curvature applies to wide landscape panels, not to tall portrait ones. The build should expose it as a per-panel option with a visible on/off difference.

### 2.4 Typography

- Arabic, right to left, white, no outline, no shadow.
- Launcher icon labels: about 11-12 px at this frame width, centred under each circle. SHOWN 03 00:06, 05 00:43.
- HUD instruction text: about 13 px, two lines, centred inside a translucent pill. SHOWN 05 00:20.
- Numbers are Western digits, Arabic words: "الأضواء: 0 من 3" (05 00:20), "اليوم 1" (06 00:23), "المرحلة 1" (05 00:45), "20" on the level grid (05 00:43).
- Captions burned into the clips are not part of the app.

---

## 3. ENVIRONMENT LAYER

### 3.1 Default environment: your room

The live rear camera image fills the frame edge to edge, at eye level, and panels float in front of it. SHOWN 01 00:00-00:02 (curtains, desk, keyboard, cutting mat, hand entering the frame), 06 00:00, 07 00:03.

The camera image is the bottom layer of the whole app. Nothing is drawn over it except panels, chrome and HUD. No vignette, no blur, no darkening. SHOWN 01 00:22-00:41.

### 3.2 Environment menu

SHOWN 03 00:32-00:34.

- While the menu is open the background goes to black, so the room disappears (03 00:34). This is the only moment the camera image is hidden.
- A small dark pill sits at the upper left, about 0.21 W (120 px) wide and 0.028 H (29 px) tall, holding three glyph buttons: a list (☰), a mountain (active, drawn lighter), and a 2 × 2 grid.
- Under it, two rows of round thumbnails, about 0.095 W (55 px) diameter, spaced about 0.115 W (66 px) apart, left aligned, each with a label underneath.
- Row 1: شاطئ, سينما مظلمة (selected: white ring plus a dark film glyph instead of a photo), غرفتك (a frame glyph).
- Row 2: صالة فخمة, ليل النجوم, بحيرة.
- Selecting a thumbnail replaces the background; the menu closes and the room or the new scene returns.

### 3.3 Environments seen after selection

Beach 03 00:36. Sunset over the sea 03 00:38. Water 03 00:40. A lake with a dead tree 03 00:41. A lounge with yellow chairs 03 00:44. A bright hall 03 00:45. Night forest with a campfire 07 00:19-00:25. Dark plain under a dark sky 07 00:26-00:27. Snow 07 00:28-00:32. Misty day forest with ferns 07 00:33-00:35.

Each is a full-bleed 360-style image with the same panels floating in front. Panels drift across the frame as the view turns, which is what makes the scene feel like a place rather than a wallpaper (07 00:19-00:35). INFERRED: panels are anchored to the scene, not the camera.

### 3.4 VR mode

SHOWN 04 00:06-00:13 as an inset recording.

- The view splits into two identical rounded views side by side, each about 0.38 W (219 px) wide and 0.24 H (245 px) tall, separated by about 0.05 W (29 px) of black, both inside a black band.
- Both views show the same world: the same launcher, the same panels, the same room. They pan together when the view turns (04 00:12-00:13).
- That the two views differ by a stereo offset is not resolvable at this frame rate. UNKNOWN.
- No cursor, hand overlay or HUD is visible in either view.

---

## 4. LAUNCHER

### 4.1 Geometry

From 03 00:05-00:10 and 05 00:00-00:02, at 576 px wide:

| Element | Size | Position |
|---|---|---|
| Top pill | about 0.21 W (120 px) × 0.028 H (29 px), fully rounded, dark translucent | centred, top of the launcher block, about 0.25 H (258 px) from the top |
| Icon circle | about 0.076 W (44 px) diameter | row 1 at about 0.36 H (370 px), row 2 at about 0.46 H (470 px) |
| Icon pitch | about 0.115 W (66 px) horizontally, 0.10 H (100 px) vertically | 5 icons in row 1, 4 in row 2, row 2 centred under row 1 |
| Icon label | about 11 px, white, centred, 4 px under the circle | only visible for the two games (05 00:43) |
| Action pill | about 0.145 W (84 px) × 0.022 H (23 px) | two of them side by side, about 0.55 H (565 px) |
| Page arrow | a small chevron beside the action pills | 05 00:00-00:02 |

### 4.2 Contents

Row 1: a chat assistant (white circle, black knot glyph), WhatsApp (green circle, white handset), TikTok (black circle, white note), Instagram (gradient circle, white camera), YouTube (white circle, red play).
Row 2: photos, a compass-like browser, an orange asterisk assistant, a four-point sparkle assistant.
Action pills: خروج (exit) and رتّب قدامي (arrange in front of me). SHOWN 03 00:06.

Where the reference shows a real brand mark, the build uses a neutral placeholder of the same size, weight and colour temperature. No third-party logo ships as an asset.

### 4.3 Pages

Two pages minimum. Page 2 carries the two own games as round tiles with labels, the same action pills and a page arrow (05 00:00-00:02, 05 00:42).

### 4.4 No panel behind the launcher

The icons and pills float directly on the room with no visible container, no card, no scrim. The only chrome is the top pill and the two action pills. SHOWN 03 00:06, 07 00:00.50.

This matters: it is the single biggest visual difference from a normal Android home screen. Do not wrap the launcher in a background panel.

### 4.5 Opening and closing

- Open: an open palm facing the camera raises a round palm button beside the heel of the palm, and the launcher fades in. SHOWN 07 00:00-00:02.75. The button follows the hand.
- The palm button's glyph alternates between a 2 × 2 grid and an X, and its state tracks whether the launcher is showing: at 07 00:00.0 the grid is shown with the launcher faint; at 07 00:00.5 the X is shown with the launcher fully visible. INFERRED: grid means closed, X means open. The button is about 0.06 W (34 px) across, dark translucent, white glyph.
- Close: the same palm button (INFERRED), and the خروج action pill (label only, its press is not shown).
- The launcher slides in world space rather than sticking to the screen: at 03 00:05-00:10 it slides across the frame as the camera pans, staying attached to the room.

### 4.6 Opening content from the launcher

A pointed index finger at an icon opens that panel where the launcher was: fingertip reaches the YouTube icon at 07 00:03.25, the panel is there at 07 00:03.50. No press animation or icon highlight is resolvable. The launcher does not visibly close first; the panel takes its place. INFERRED.

---

## 5. PANEL CHROME

A panel is a rounded rectangle plus up to five chrome pieces. The chrome belongs to the panel and moves with it.

### 5.1 Control pill

SHOWN 01 00:22-00:41 (above the panel), 02 00:19-00:29 (below the panel), 07 00:05 (a browser variant).

- Shape: dark translucent, fully rounded, about 0.36 W (205 px) × 0.035 H (36 px).
- Contents, left to right, seven items with about 0.035 W (20 px) glyphs and about 0.055 W (32 px) pitch:
  1. rewind (double triangle left)
  2. play, drawn inside a filled white circle about 0.043 W (25 px) across, or pause as two bars
  3. forward (double triangle right)
  4. volume (speaker, with or without waves; a muted speaker appears at 02 00:26.7)
  5. expand (arrows out)
  6. collapse (arrows in)
  7. close (X, red)
- Placement: attached to the panel, centred on its top edge when the panel sits low in the frame (01 00:22-00:41) and on its bottom edge when the panel fills the height (02 00:19-00:29). INFERRED rule: the pill takes the edge nearer the viewer's centre.
- The pill is not a global overlay. Two panels in 06 00:00-00:02 each carry their own chrome.

### 5.2 Media bar

A thin bar just outside the panel's bottom edge: about 0.35 W (200 px) × 0.006 H (6 px), rounded ends, with a round knob about 0.045 W (26 px) at the current position. White when idle, blue while the panel is grabbed or gazed. SHOWN 01 00:36.0-00:37.0, 01 00:41.25-00:41.75, 02 00:21.7-00:23.7.

### 5.3 Handle bar

A white rounded bar inside the panel's bottom edge, centred: about 0.21 W (120 px) × 0.006 H (6 px). It is the drag affordance for the whole panel. On pinch it tints pink. SHOWN 01 00:22, 03 00:12, 07 00:03.75-00:04.75.

### 5.4 Corner bracket

An L-shaped white bracket at the panel's bottom-right corner, arms about 0.045 W (26 px), 2 px strokes, drawn just outside the corner. It is the resize affordance. Visible on the panel being addressed (03 00:00, 03 00:15-00:16, 07 00:05.75). It does not change colour on grab, as far as the frames resolve.

### 5.5 Browser chrome for web panels

Panels holding a site carry a different pill: back, reload, expand, close, drawn the same size and material as the media pill (07 00:05). A second, wider pill under it holds the in-app input row seen across clips: chevron up, up arrow, handset, microphone, search, forward arrow, about 0.42 W (240 px) wide (03 00:12, 06 00:03). Arabic keyboard appears below that row when a field is focused (03 00:28-00:31), keys about 0.09 W with مسافة and EN present.

### 5.6 Focus

One panel is addressed at a time. The addressed panel shows its bracket, its bar is live, and its chrome is fully opaque; the others keep their chrome but read quieter. SHOWN 06 00:00-00:05 (three panels, one resized and addressed). The exact dimming is not resolvable. INFERRED: unfocused panels drop to about 85% opacity.

---

## 6. CURSOR AND DWELL

### 6.1 Cursor

A white ring at the exact centre of the frame, about 0.033 W (19 px) outer diameter, 2 px stroke, transparent inside, no shadow. It stays centred while the world moves behind it. SHOWN 02 00:12-00:18.

### 6.2 Dwell

- The ring fills like a pie from the top, clockwise, in white, while the cursor rests on a target. About a quarter filled at 02 00:21.7, more at 02 00:23.0, nearly full at 02 00:23.7. INFERRED duration: about 1.6-2.0 s to full.
- The target reacts: the media bar under the panel turns blue while the cursor is on it (02 00:21.7-00:23.7).
- What happens when the fill completes is not shown. UNKNOWN: whether it pulses, whether the ring empties, whether the action fires at full or slightly before.
- The cursor is not drawn when hand tracking is driving the interface. No cursor appears in 01 00:36-00:41 or 07 00:00-00:08, where the hand is the pointer.

---

## 7. HAND OVERLAY

### 7.1 Style

SHOWN 01 00:36.00-00:41.75, the only clip where the skeleton is drawn.

- Every joint is a filled white circle about 0.012 W (7 px) across; the fingertips are slightly larger, about 0.016 W (9 px).
- Bones are straight white lines, about 2 px, connecting adjacent joints, including across the palm.
- The whole overlay is white with no colour, drawn on top of the hand in the camera image, at about 90% opacity.
- At the pinch, a larger white dot sits at the thumb-index contact, with a soft white glow around it about 0.06 W (34 px) across (01 00:36.5).
- The overlay tracks the hand closely; lag is not resolvable at 4 fps.

### 7.2 When it is off

07 00:00-00:08 shows hand control with no skeleton at all, only the palm button and the panel reactions. So the overlay is a separate, switchable layer, not an inseparable part of hand tracking. SHOWN.

### 7.3 Palm button

A round dark translucent button, about 0.06 W (34 px), with a white glyph that flips between a 2 × 2 grid and an X, floating beside the heel of the palm and following it. SHOWN 07 00:00.00-00:02.50. It is the only chrome that attaches to a body part.

---

## 8. GESTURES AS SEEN

| Gesture | Evidence | What the UI does |
|---|---|---|
| Open palm toward the camera | 07 00:00-00:02.50 | Palm button appears beside the hand, launcher fades in, glyph flips to X |
| Point with the index finger | 07 00:02.75-00:03.50 | Fingertip on a launcher icon opens that panel where the launcher was |
| Pinch the handle bar and move | 07 00:03.75-00:05.00 | Bar tints pink, panel follows the hand to the right while the room stays still |
| Pinch the corner bracket and move | 07 00:05.75-00:07.75 | Panel shrinks as the hand comes in, grows as it goes out, aspect kept |
| Pinch on the control pill | 01 00:38.00-00:40.75 | Play becomes pause at 01 00:38.75; the icon under the pinch is not resolvable, so the exact target is INFERRED |
| Pinch the handle bar again | 01 00:41.25-00:41.75 | Bar turns blue again; the panel's place in frame shifts at 01 00:41.0-00:41.25 |

Two hands never appear at once (the left hand leaves at 07 00:02.50, the right enters at 00:02.75). Depth movement toward the camera is never shown. A pinch on content inside a panel (a "click" on a web page) is claimed by the caption at 07 00:05-00:06 and never shown. UNKNOWN.

---

## 9. PANELS IN SPACE

### 9.1 Default size and spacing

- A portrait panel at rest covers about 0.72 W (415 px) and about 0.55 H (560 px) of the frame, centred, at what looks like 1.2-1.5 m. INFERRED distance; the frames carry no scale reference.
- Panels are placed side by side with a gap of about 0.06 W (35 px) and overlap the frame edges when several are open (06 00:00-00:05, 06 00:13-00:22, 07 00:19-00:35).
- Wide panels are about 0.95 W (550 px) by 0.42 H (430 px) and read curved (07 00:05, 06 00:14).

### 9.2 Behaviour when several are open

- Panels sit in a shallow arc facing the viewer, not on one flat plane. INFERRED from the curved edges and the way side panels angle in (06 00:05, 07 00:19).
- A panel being addressed comes forward and keeps its place; the others stay where they were (06 00:00-00:05).
- Panels do not reflow or tile. Each keeps its own position, size and content.

### 9.3 Anchor

Panels hold their direction in the room as the view turns: they slide across the frame when the camera pans, and return when it comes back (03 00:05-00:10, 07 00:19-00:35). Whether they hold position when the viewer walks is UNKNOWN, and the reference removed ARCore at 02 00:05-00:07, so translation anchoring is not proven.

---

## 10. HUD AND IN-WORLD INSTRUCTION PANELS

These belong to the games and are drawn in the same visual language as the rest, not as Android views on top.

- Top-centre hint panel: dark translucent, rounded, two lines of white Arabic, about 0.44 W (255 px) wide, at about 0.12 H from the top. SHOWN 05 00:20 ("اجمع ثلاث أضواء، وبعدين دوّر على باب الخروج").
- Bottom-centre counter pill: dark translucent, one line, about 0.15 W (85 px), at about 0.94 H. SHOWN 05 00:20 ("الأضواء: 0 من 3").
- Progress bar: a thin bar appears under the counter from about 05 00:34. INFERRED: a stamina or timer bar.
- Game top bar: a wide translucent strip with a yellow bar and "اليوم 1" at the top of the castle game (06 00:23-00:38).
- Build menu: a translucent panel over the world with a question heading and a grid of four tiles, one ringed when addressed (06 00:29-00:32).
- Level grid: a titled grid of numbered cells with lock glyphs on the locked ones, one cell ringed (05 00:43).

---

## 11. MOTION

The clips are 30 fps but the UI was sampled at 1-4 fps, so these are inferred shapes with rough durations. Mark them INFERRED in the build and tune them against the reference.

| Transition | What it looks like | Rough duration |
|---|---|---|
| Panel open | fades and scales up from about 0.9 to full, anchored where the launcher icon was (07 00:03.25-00:03.50) | 180-250 ms |
| Panel close | reverse of open, no spin, no slide | 180-250 ms |
| Launcher open/close | fade with a small scale, icons appear together, not staggered (07 00:00.0-00:00.5) | 200-300 ms |
| Focus change | the addressed panel comes forward with a small scale step, others hold | 150-200 ms |
| Move by hand | one to one with the pinch, no easing, no inertia, stops when the hand stops (07 00:04.00-00:04.75) | instant |
| Resize by hand | corner follows the pinch, aspect preserved (07 00:05.75-00:07.75) | instant |
| Bar state | white to blue on grab, blue to white on release, quick fade (01 00:36.0-00:37.25) | about 120 ms |
| Dwell fill | linear pie fill, clockwise (02 00:21.7-00:23.7) | 1.6-2.0 s |

No decorative effects appear anywhere: no particles, no glow on panels, no spring bounce, no 3D flip. The only soft effect is the white glow at the pinch point.

---

## 12. ARABIC AND TEXT RULES

- All app text is Arabic, right to left. Labels under icons are centred, not right aligned.
- Panel content that is a web page keeps its own direction, which for these sites is Arabic right to left or English left to right as the site decides (06 00:03).
- Numbers inside Arabic sentences are Western digits, ordered left to right inside the right-to-left sentence: "الأضواء: 0 من 3", "اليوم 1", "المرحلة 1".
- Text is sized to stay legible through a viewer lens: nothing smaller than about 11 px at this frame width for labels, 13 px for HUD, 16 px for headings.
- No Latin transliteration in app text. English appears only inside third-party content and the EN key of the keyboard.

---

## 13. REFERENCE TABLE — WHAT TO REPRODUCE, FROM WHERE

| # | Surface | Clip and timestamp | What must match |
|---|---|---|---|
| 1 | Room passthrough with panels | 01 00:00-00:02, 01 00:22-00:41 | Full-bleed camera image, panels floating over it, no scrim |
| 2 | Control pill | 01 00:25.5, 01 00:37, 02 00:19-00:29 | Seven items in this order, dark pill, play in a filled white circle, red X |
| 3 | Media bar and knob | 01 00:36-00:37, 02 00:21.7-00:23.7 | Thin bar with a round knob, white idle, blue active |
| 4 | Handle bar | 01 00:22, 03 00:12, 07 00:04.0 | White 120 × 6 bar inside the bottom edge, pink tint on pinch |
| 5 | Corner bracket | 03 00:00, 03 00:15, 07 00:05.75 | L bracket outside the bottom-right corner, only on the addressed panel |
| 6 | Launcher | 03 00:06, 05 00:00-00:02 | No background panel, top pill with three glyphs, 5 + 4 round icons, two action pills |
| 7 | Launcher page 2 | 05 00:00-00:02, 05 00:42 | Two game tiles with labels, page arrow |
| 8 | Palm button | 07 00:00-00:02.5 | Round, follows the palm heel, grid/X glyph, about 34 px |
| 9 | Centre cursor | 02 00:12-00:18 | White ring at exact centre, 19 px, stays centred while the world moves |
| 10 | Dwell fill | 02 00:21.7-00:23.7 | White pie fill, about 2 s, target turns blue |
| 11 | Hand overlay | 01 00:36-00:41 | White joints and bones, larger pinch dot, glow at the pinch |
| 12 | Hand control without overlay | 07 00:00-00:07.75 | Point to open, pinch to move, pinch corner to resize, no skeleton drawn |
| 13 | Curved wide panel | 03 00:01-00:04, 03 00:12, 06 00:14 | Bow on all four edges, content following the curve |
| 14 | Environment menu | 03 00:32-00:34 | Black background, left-aligned three-glyph pill, six round thumbnails with Arabic labels, ringed selection |
| 15 | Environment scenes | 03 00:36-00:45, 07 00:19-00:35 | Full-bleed scene, panels anchored to the scene, not the camera |
| 16 | VR mode | 04 00:06-00:13 | Two identical rounded views side by side inside a black band, panning together |
| 17 | HUD hint and counter | 05 00:20 | Top-centre two-line pill, bottom-centre counter pill |
| 18 | Game top bar and build menu | 06 00:23-00:38 | Translucent strip with day counter, four-tile translucent build menu with a ringed tile |
| 19 | Keyboard row | 03 00:12, 03 00:28-00:31, 06 00:03 | Six-item input pill, Arabic keyboard below it, مسافة and EN keys |
| 20 | Browser pill on a web panel | 07 00:05 | Back, reload, expand, close, same size and material as the media pill |

---

## 14. WHAT THE CLIPS DO NOT SHOW

These cannot be claimed from the reference. Each needs its own test, and the build must not present them as matching the video.

1. Hands tracked while the phone is inside a viewer. Every hand shot is a single full-frame view (01 00:36-00:41, 07 00:00-00:07.75); VR mode never appears with a hand (04 00:06-00:13).
2. The result of a completed dwell. The fill is shown, the press is not (02 00:21.7-00:23.7).
3. Any controller in frame. PlayStation, Xbox, mouse and keyboard exist only as captions (02 00:24-00:29, 07 00:15-00:18).
4. Voice search working. Only a microphone glyph (03 00:27).
5. Typing on the Arabic keyboard. It appears, no key is pressed (03 00:28-00:31).
6. The QR scan that connects the laptop, and whether the phone can control it (06 00:08-00:22).
7. Any gameplay input in the three own games. No cursor, hand or controller is visible in 05 00:03-00:59 or 06 00:23-00:38.
8. Whether Roblox, CrazyGames, YouTube, Instagram or TikTok are playable, as opposed to loading their pages (06 00:00-00:07, 07 00:08-00:18).
9. Latency, frame rate, heat and battery under load. Heat is only a caption plus a thermometer graphic (01 00:31-00:39).
10. Positional anchoring when walking. Only rotation is observable (07 00:19-00:35).
11. What خروج and رتّب قدامي do when pressed (03 00:06).
12. Whether the two VR views are a true stereo pair (04 00:06-00:13).

---

## 15. ACCEPTANCE CHECKLIST FOR INSTINCT-AR

A surface counts as done only when a screen capture from our build, taken at the same content state, can be placed beside the reference frame and shows the same hierarchy and the same controls in the same places.

| Surface | Pass condition |
|---|---|
| Room layer | Camera image fills the frame at 9:16 with no scrim, no vignette, no letterbox; panels composited above it |
| Panel chrome | Seven-item control pill, media bar with knob, handle bar and corner bracket present, correctly attached, correct colours in idle and active states |
| Launcher | Icons float with no container; top pill with three glyphs; 5 + 4 grid; two action pills; second page reachable |
| Cursor | Ring at exact centre, 19 px at 576 wide, unaffected by view rotation |
| Dwell | Visible pie fill, about 2 s, target feedback, single fire per dwell |
| Hand overlay | 21 joints, bones, pinch dot and glow; toggleable off without losing hand control |
| Gestures | Point to open, pinch-drag to move, pinch corner to resize, palm to raise the launcher, each within the tolerances in section 8 |
| Environments | Menu matches layout and labels; six scenes; panels anchored to the scene |
| VR mode | Two identical rounded views, correct gap and border, both panning together |
| HUD | Top hint pill, bottom counter pill, game top bar and build menu drawn in-world, in the same chrome language |
| Arabic | Right-to-left, centred labels, Western digits, minimum sizes respected, readable through a lens |
| Motion | Durations within the ranges in section 11, no effects the reference lacks |

Parity for any of these needs a real phone, a person performing the gesture, and a recording compared against the clip. A green build, passing unit tests or a screenshot alone does not establish it.

# The chrome theme

One page for anyone touching a surface: the tokens, where they live, what changed from the measured
reference and why. Everything here is in the reference frame's pixels (576 wide), the same space as
`Spec`. The painter scales by `viewWidth / 576`, so 12.5 px here is 23 px on a 1080-wide phone.

## Where the numbers live

| File | Owns |
|---|---|
| `core/Theme.kt` | type scale, stroke weights, elevation constants, launcher scrim, `TextWeight` |
| `core/Motion.kt` | every duration and easing curve, and the open-scale helper |
| `core/Glass.kt` | the material: two elevation layers, smoked tint, specular band, rim, top edge |
| `core/Spec.kt` | `Palette` (colours) and the geometry of every surface and hit target |
| `core/ScenePainter.kt` | draws every surface out of those tokens |

Nothing outside these files should hard-code a colour, a text size or a duration. If a surface needs a
new value, it goes in `Theme` first.

## Type

| Token | Value | Used for |
|---|---|---|
| `Theme.LABEL_TILE` | 14 | the label under a launcher tile |
| `Theme.LABEL_ACTION` | 15 | the Arabic label inside an action pill |
| `Theme.LABEL_ENV` | 12 | the label under an environment thumbnail |
| `Theme.TEXT_HUD` | 15 | HUD instruction lines |
| `Theme.TEXT_COUNTER` | 12 | the HUD counter pill |

Chrome text is drawn at `TextWeight.MEDIUM`. The phone maps that to the platform's `sans-serif-medium`
face, which for Arabic resolves to Noto Naskh Arabic at a heavier weight; no font is bundled. The
desktop preview asks for Noto Naskh Arabic explicitly, because that is the face the phone draws Arabic
in and a review image in a different family is not a review of the phone.

Labels are placed by their ink, not by their font box: `Canvas2D.textInk` returns the ink box relative
to the baseline on both platforms and `centredBaseline` puts its middle where the middle belongs. The
old code multiplied the size by 0.82 or 0.36 and every Arabic label sat low in its pill.

Labels that would not fit are shortened with `...` inside `fittedLabel`, never allowed to run into a
neighbour.

## Colour

`Palette` keeps the reference's roles; the values were retuned so one chrome reads the same on a white
wall and a dark one.

| Role | Value | Note |
|---|---|---|
| `CHROME_FILL` / `CHROME_FILL_STRONG` | `#121317` at 72% / 88% | fallback when the platform cannot blur a backdrop |
| `GLYPH` / `GLYPH_DIM` | white / white at 70% | active and inactive glyphs |
| `ACCENT` | `#2F7BFF` | the media bar while grabbed or gazed |
| `DANGER` | `#FF453A` | the close glyph only |
| `GRAB_TINT` | `#FF8FA3` | the handle bar while pinched |
| `CONTENT_EDGE` | white at 18% | the hairline around a panel |

The chrome tint is deliberately neutral: a tinted chrome picks up the room's colour and every pill
reads a different shade on a different wall.

## Elevation

Every chrome surface gets a tight contact shadow (`Theme.SHADOW_CONTACT`) and a wider soft one
(`Glass.OUTER`), then the tint, one specular band across the top third (`Glass.SPECULAR`, white at
12%), a hairline rim (`Glass.RIM`) and a one-pixel bright top edge (`Glass.EDGE`). The specular band
used to cover nearly half the height, which is what made the pills look like plastic.

The handle bar, the media bar knob and the corner bracket get their own small shadow, because they are
the three pieces that also sit on white page content.

## Motion

`Motion` holds the durations from `docs/UI-SPEC.md` section 11. Nothing in the app animates yet: the
launcher appears and a panel opens on the next frame. The tokens are there so the first transition
that is added does not invent its own numbers.

| Transition | Duration | Curve |
|---|---|---|
| panel open / close | 220 / 200 ms | `easeOutCubic`, scale 0.94 to 1 |
| launcher open | 260 ms | `easeOutCubic`, icons together, not staggered |
| focus change | 180 ms | `easeOutCubic` |
| media bar white to blue | 120 ms | `easeInOutCubic` |
| tile press | 90 ms | none, a state |

No bounce, no spring, no overshoot, no particles: the reference has none.

## Deviations from `docs/UI-SPEC.md`, and why

Each of these is a visible difference from the measured reference frame. They are listed so nobody
has to rediscover them.

1. **A label under every launcher tile** (section 4.1 says only the two games carry one). The reference
   labels the games because every other icon is a brand mark the eye already knows. On the phone the
   launcher shows the user's own installed apps, where a label is the only thing that says which is
   which. The label is fitted to its column and carries a shadow pass so it reads over a bright wall.
2. **Tile labels at 14 px** (measured 11-12). At 11 px the Arabic sat too small to read at arm's length
   in a viewer; 14 px is the smallest that stays legible over a camera image.
3. **Environment thumbnails show their own panorama** instead of one grey placeholder drawn ten times.
   The reference shows real photos of the places. The two slots with no panorama (the dark cinema and
   the live room) keep a drawn glyph.
4. **`ENV_PITCH` 72** (measured 66) so the longest label, «سينما مظلمة», fits its column without
   colliding with the next slot. Slot one does not move, so its hit target is unchanged.
5. **`CURVATURE_SHADE` 0.18** (was 0.34). At 0.34 a white page read as a sheet of brushed metal rather
   than a curved screen.
6. **The launcher dims the room by 16%** (the reference has no scrim). This is the least dim that keeps
   white labels legible over a bright wall.
7. **`TextWeight.MEDIUM` for chrome text.** The reference was measured on a phone whose system face is
   already heavier than the regular weight a canvas draws by default.

## What this does not do

- It does not touch hit targets. `scripts/capture-scenes.sh` taps the same coordinates as before: the
  action pills, the palm button, the first tile, the environment pill and its first slot, the panel
  rectangle, the pill glyphs and the media bar all keep their geometry.
- It does not animate anything yet (see Motion).
- It does not prove anything about a real phone. The preview renders the same painter the phone runs,
  but it is not a device capture; the emulator screenshots in CI are the evidence that the app draws.

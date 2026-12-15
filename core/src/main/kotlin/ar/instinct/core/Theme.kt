package ar.instinct.core

/**
 * The one place the chrome's type, weight, stroke and elevation numbers live.
 *
 * Every value is in the reference frame's pixels (576 wide), the same space as [Spec], so the phone
 * and the desktop preview draw the same thing. On a 1080-wide phone multiply by 1.875: the smallest
 * label here, 12.5 px, is 23 px on the glass, which is still readable through a viewer lens.
 *
 * Source for the sizes: docs/UI-SPEC.md section 12 (nothing smaller than 11 px for labels, 13 px for
 * HUD text) and section 2.4. Where the reference measurement and legibility disagreed, the larger
 * value wins and the deviation is written down in docs/UI-THEME.md.
 */
object Theme {

    /** Tile labels under the launcher icons. */
    const val LABEL_TILE = 14f

    /** The Arabic label inside an action pill. */
    const val LABEL_ACTION = 15f

    /** The Arabic label under an environment thumbnail. */
    const val LABEL_ENV = 12f

    /** HUD instruction lines. */
    const val TEXT_HUD = 15f

    /** The small HUD counter pill. */
    const val TEXT_COUNTER = 12f

    /** Every stroked glyph on chrome: chevrons, arrows, the speaker, the bracket. */
    const val STROKE_GLYPH = 1.9f

    /** The one place a heavier stroke is deliberate: the destructive close glyph. */
    const val STROKE_DANGER = 2.3f

    /** Hairline edges: panel outline, icon ring, glass rim. */
    const val STROKE_HAIRLINE = 1f

    /** Gap between a tile's circle and its label baseline box. */
    const val LABEL_GAP_TILE = 10f

    /** How much a label is shortened before it is allowed to touch its neighbour. */
    const val LABEL_TRIM = 6f

    /** Vertical space a label may occupy under a thumbnail before it collides with the row below. */
    const val LABEL_ENV_ROOM = 16f

    // Elevation. Two layers: a tight contact shadow and a wide soft one, so chrome separates from a
    // bright room without a hard outline.
    const val SHADOW_CONTACT = 0x40000000
    const val SHADOW_SOFT = 0x1F000000
    const val RIM_LIGHT = 0x2EFFFFFF
    const val RIM_DARK = 0x33000000

    /** A dark plate behind a label, only as wide as the text, so the room stays visible. */
    const val LABEL_SHADOW = 0x8A000000.toInt()

    /** How strongly the launcher dims the room while it is open. The reference has no scrim; this
     *  is the least dim that keeps white labels legible over a bright wall. */
    const val LAUNCHER_SCRIM = 0.16f
}

/**
 * Weight for chrome text. The phone maps MEDIUM to the platform's medium face, which for Arabic is
 * Noto Naskh Arabic at a heavier weight; the preview maps it to the bold face of the same family.
 * Chrome text sits on a camera image, where a regular weight disappears.
 */
enum class TextWeight { REGULAR, MEDIUM }

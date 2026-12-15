package ar.instinct.core

/**
 * The glass finish for chrome: two elevation layers, a dark smoked tint, one specular band along the
 * top edge and a hairline rim.
 *
 * It is drawn, not blurred. The real blurred backdrop is asked for first (see
 * [Canvas2D.drawFrostedBackdrop]); when the platform cannot supply one, the tint stays opaque enough
 * to keep white Arabic legible on its own. That fallback is why the tint is dark and neutral: a light
 * tint turned every pill pale as soon as the room behind it was bright.
 *
 * Every number here is in reference-frame pixels. Chrome never gets a coloured drop shadow, a glow or
 * a gradient that follows the room's colour; the reference has none, and a tinted chrome reads as a
 * different material on every wall.
 */
object Glass {

    /** Fallback tint when no backdrop blur is available: near-opaque so text stays legible. */
    const val TOP = 0xD12A2B31.toInt()
    const val BOTTOM = 0xE0121317.toInt()

    /** Tint laid over the blurred room. Low enough for the room to read through, dark enough for text. */
    const val FROST_TOP = 0x8C14151A.toInt()
    const val FROST_BOTTOM = 0xA80E0F12.toInt()

    /** Hairline rim: the line that reads as glass under a bright room. */
    const val RIM = 0x2EFFFFFF

    /** The bright edge along the very top of a pill, one hairline wide. */
    const val EDGE = 0x59FFFFFF

    /** Specular band across the top third. Deliberately weak: a strong one looks like plastic. */
    const val SPECULAR = 0x1FFFFFFF

    /** Inner shade along the bottom edge, which is what gives a flat fill a thickness. */
    const val SHADE = 0x33000000

    /** Contact and soft shadows, from [Theme]. */
    const val OUTER = 0x3D000000

    fun surface(c: Canvas2D, l: Float, t: Float, r: Float, b: Float, radius: Float, enabled: Boolean = true) {
        if (!enabled) {
            c.fillRoundRect(l, t, r, b, radius, Palette.CHROME_FILL_STRONG)
            return
        }
        val h = (b - t).coerceAtLeast(1f)
        // Elevation: a tight contact shadow and a wider soft one, both only below the shape, so the
        // chrome separates from a bright wall without an outline that would read as a border.
        c.fillRoundRect(l - 1.5f, t + 1f, r + 1.5f, b + 3.5f, radius + 1.5f, OUTER)
        c.fillRoundRect(l, t + 0.8f, r, b + 1.6f, radius, Theme.SHADOW_CONTACT)

        val frosted = c.drawFrostedBackdrop(l, t, r, b, radius)
        if (frosted) {
            c.fillRoundRectGradient(l, t, r, b, radius, FROST_TOP, FROST_BOTTOM)
        } else {
            c.fillRoundRectGradient(l, t, r, b, radius, TOP, BOTTOM)
        }
        // One specular band, top third only, fading to nothing.
        c.fillRoundRectGradient(l + 1f, t + 1f, r - 1f, t + h * 0.34f, radius * 0.8f, SPECULAR, 0x00FFFFFF)
        // Rim, then the crisp top edge that reads as a bevel at a glance.
        c.strokeRoundRect(l, t, r, b, radius, RIM, Theme.STROKE_HAIRLINE)
        c.fillRoundRect(l + radius * 0.55f, t + 0.5f, r - radius * 0.55f, t + 1.4f, 0.5f, EDGE)
        c.fillRoundRect(l + 2f, b - 2.2f, r - 2f, b - 1.2f, 0.6f, SHADE)
    }

    fun circle(c: Canvas2D, cx: Float, cy: Float, radius: Float, enabled: Boolean = true) {
        surface(c, cx - radius, cy - radius, cx + radius, cy + radius, radius, enabled)
    }
}

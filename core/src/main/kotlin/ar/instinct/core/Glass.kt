package ar.instinct.core

/**
 * Liquid Glass finish for chrome: layered translucency, a specular band along the top edge, a bright
 * rim and a soft bottom shade, plus a one-pixel outer shadow so a pill still separates from a bright
 * room. It is drawn, not blurred: there is no full-frame backdrop blur, which keeps the cost close to
 * a flat fill and leaves a plain translucent fallback for weaker devices.
 */
object Glass {
    const val TOP = 0xCC3C3C46.toInt()
    const val BOTTOM = 0xA3141419.toInt()
    const val RIM = 0x66FFFFFF
    const val SPECULAR = 0x3DFFFFFF
    const val SHADE = 0x40000000
    const val OUTER = 0x38000000
    // The frost tint stays dark on purpose: the blur supplies the room, the tint supplies the
    // chrome. A white tint turned every pill pale as soon as the room behind it was bright.
    const val FROST_TOP = 0xA8141416.toInt()
    const val FROST_BOTTOM = 0xC4121216.toInt()

    fun surface(c: Canvas2D, l: Float, t: Float, r: Float, b: Float, radius: Float, enabled: Boolean = true) {
        if (!enabled) {
            c.fillRoundRect(l, t, r, b, radius, Palette.CHROME_FILL_STRONG)
            return
        }
        val h = (b - t).coerceAtLeast(1f)
        c.fillRoundRect(l - 1f, t + 1f, r + 1f, b + 2.5f, radius + 1f, OUTER)
        // Frost: the real blurred backdrop when the platform can provide it, then a lighter tint so
        // the blur reads through. Without a backdrop the tint stays opaque enough to keep text legible.
        val frosted = c.drawFrostedBackdrop(l, t, r, b, radius)
        if (frosted) {
            c.fillRoundRectGradient(l, t, r, b, radius, FROST_TOP, FROST_BOTTOM)
        } else {
            c.fillRoundRectGradient(l, t, r, b, radius, TOP, BOTTOM)
        }
        c.fillRoundRectGradient(l + 1.5f, t + 1.5f, r - 1.5f, t + h * 0.42f, radius * 0.75f, SPECULAR, 0x00FFFFFF)
        c.strokeRoundRect(l, t, r, b, radius, RIM, 1f)
        // crisp top edge, the line that reads as glass under a bright room
        c.fillRoundRect(l + radius * 0.5f, t + 0.5f, r - radius * 0.5f, t + 1.6f, 0.6f, 0x59FFFFFF)
        c.fillRoundRect(l + 2f, b - 2.5f, r - 2f, b - 1f, 1f, SHADE)
    }

    fun circle(c: Canvas2D, cx: Float, cy: Float, radius: Float, enabled: Boolean = true) {
        surface(c, cx - radius, cy - radius, cx + radius, cy + radius, radius, enabled)
    }
}

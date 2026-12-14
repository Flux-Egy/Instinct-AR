package ar.instinct.core

/**
 * Liquid Glass finish for chrome: layered translucency, a specular band along the top edge, a bright
 * rim and a soft bottom shade, plus a one-pixel outer shadow so a pill still separates from a bright
 * room. It is drawn, not blurred: there is no full-frame backdrop blur, which keeps the cost close to
 * a flat fill and leaves a plain translucent fallback for weaker devices.
 */
object Glass {
    const val TOP = 0xC234343C.toInt()
    const val BOTTOM = 0xA3141419.toInt()
    const val RIM = 0x4DFFFFFF
    const val SPECULAR = 0x30FFFFFF
    const val SHADE = 0x40000000
    const val OUTER = 0x38000000

    fun surface(c: Canvas2D, l: Float, t: Float, r: Float, b: Float, radius: Float, enabled: Boolean = true) {
        if (!enabled) {
            c.fillRoundRect(l, t, r, b, radius, Palette.CHROME_FILL_STRONG)
            return
        }
        val h = (b - t).coerceAtLeast(1f)
        c.fillRoundRect(l - 1f, t + 1f, r + 1f, b + 2.5f, radius + 1f, OUTER)
        c.fillRoundRectGradient(l, t, r, b, radius, TOP, BOTTOM)
        c.fillRoundRectGradient(l + 1.5f, t + 1.5f, r - 1.5f, t + h * 0.42f, radius * 0.75f, SPECULAR, 0x00FFFFFF)
        c.strokeRoundRect(l, t, r, b, radius, RIM, 1f)
        c.fillRoundRect(l + 2f, b - 2.5f, r - 2f, b - 1f, 1f, SHADE)
    }

    fun circle(c: Canvas2D, cx: Float, cy: Float, radius: Float, enabled: Boolean = true) {
        surface(c, cx - radius, cy - radius, cx + radius, cy + radius, radius, enabled)
    }
}

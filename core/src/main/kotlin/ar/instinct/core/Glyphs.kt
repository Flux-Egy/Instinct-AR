package ar.instinct.core

/**
 * Every glyph the interface draws, in one place, so a window's chrome and a panel's control pill
 * draw the same shapes at the same size. Coordinates are reference-frame pixels.
 */
object Glyphs {

    fun pillIcon(c: Canvas2D, icon: PillIcon, x: Float, y: Float, g: Float = Spec.CONTROL_GLYPH) {
        // The type scale's stroke, not a number per glyph: every stroked glyph on chrome shares one
        // weight, which is what makes the pill read as one row of marks.
        val stroke = Theme.STROKE_GLYPH
        when (icon) {
            PillIcon.PLAY -> {
                c.fillCircle(x, y, Spec.PLAY_CIRCLE / 2f, Palette.GLYPH)
                c.fillPolygon(
                    floatArrayOf(x - g * 0.12f, y - g * 0.22f, x + g * 0.24f, y, x - g * 0.12f, y + g * 0.22f),
                    Palette.BLACK
                )
            }
            PillIcon.PAUSE -> {
                c.fillCircle(x, y, Spec.PLAY_CIRCLE / 2f, Palette.GLYPH)
                c.fillRoundRect(x - g * 0.17f, y - g * 0.21f, x - g * 0.05f, y + g * 0.21f, 1.4f, Palette.BLACK)
                c.fillRoundRect(x + g * 0.05f, y - g * 0.21f, x + g * 0.17f, y + g * 0.21f, 1.4f, Palette.BLACK)
            }
            PillIcon.REWIND -> {
                chevron(c, x + 2f, y, g * 0.26f, 1f, Palette.GLYPH, stroke)
                chevron(c, x - 3f, y, g * 0.26f, 1f, Palette.GLYPH, stroke)
            }
            PillIcon.FORWARD -> {
                chevron(c, x - 2f, y, g * 0.26f, -1f, Palette.GLYPH, stroke)
                chevron(c, x + 3f, y, g * 0.26f, -1f, Palette.GLYPH, stroke)
            }
            PillIcon.VOLUME, PillIcon.MUTE -> {
                val speaker = floatArrayOf(
                    x - g * 0.30f, y - g * 0.09f,
                    x - g * 0.13f, y - g * 0.09f,
                    x + g * 0.05f, y - g * 0.27f,
                    x + g * 0.05f, y + g * 0.27f,
                    x - g * 0.13f, y + g * 0.09f,
                    x - g * 0.30f, y + g * 0.09f
                )
                c.fillPolygon(speaker, Palette.GLYPH)
                if (icon == PillIcon.VOLUME) {
                    // Two sound waves as real arcs rather than a circle, so the glyph reads as a
                    // speaker at a glance instead of a letter O next to a box.
                    c.strokeArc(x + g * 0.10f, y, g * 0.20f, -55f, 110f, Palette.GLYPH, stroke * 0.85f)
                    c.strokeArc(x + g * 0.10f, y, g * 0.36f, -55f, 110f, Palette.GLYPH, stroke * 0.85f)
                } else {
                    c.line(x + g * 0.16f, y - g * 0.15f, x + g * 0.34f, y + g * 0.15f, Palette.GLYPH, stroke)
                    c.line(x + g * 0.34f, y - g * 0.15f, x + g * 0.16f, y + g * 0.15f, Palette.GLYPH, stroke)
                }
            }
            PillIcon.EXPAND -> {
                // One arrow per diagonal, out from the middle: four heads crowded into 20 px read as
                // a single crossed blob.
                arrow(c, x - g * 0.04f, y + g * 0.04f, x + g * 0.30f, y - g * 0.30f, Palette.GLYPH)
                arrow(c, x + g * 0.04f, y - g * 0.04f, x - g * 0.30f, y + g * 0.30f, Palette.GLYPH)
            }
            PillIcon.COLLAPSE -> {
                arrow(c, x + g * 0.30f, y - g * 0.30f, x - g * 0.04f, y + g * 0.04f, Palette.GLYPH)
                arrow(c, x - g * 0.30f, y + g * 0.30f, x + g * 0.04f, y - g * 0.04f, Palette.GLYPH)
            }
            PillIcon.CLOSE -> {
                val a = g * 0.25f
                c.line(x - a, y - a, x + a, y + a, Palette.DANGER, Theme.STROKE_DANGER)
                c.line(x + a, y - a, x - a, y + a, Palette.DANGER, Theme.STROKE_DANGER)
            }
            PillIcon.BACK -> chevron(c, x, y, g * 0.32f, 1f, Palette.GLYPH, stroke)
            PillIcon.RELOAD -> {
                // An open ring with a head, the way a reload glyph reads: not a closed circle.
                c.strokeArc(x, y, g * 0.28f, -50f, 280f, Palette.GLYPH, stroke)
                c.fillPolygon(
                    floatArrayOf(x + g * 0.30f, y - g * 0.34f, x + g * 0.52f, y - g * 0.18f, x + g * 0.24f, y - g * 0.02f),
                    Palette.GLYPH
                )
            }
        }
    }

    fun chevron(c: Canvas2D, x: Float, y: Float, r: Float, dir: Float, color: Int = Palette.GLYPH, width: Float = 2f) {
        c.polyline(floatArrayOf(x + r * dir, y - r, x - r * dir, y, x + r * dir, y + r), color, width)
    }

    fun arrow(c: Canvas2D, fromX: Float, fromY: Float, toX: Float, toY: Float, color: Int) {
        c.line(fromX, fromY, toX, toY, color, 1.8f)
        val dx = toX - fromX
        val dy = toY - fromY
        val len = kotlin.math.sqrt(dx * dx + dy * dy)
        if (len < 0.01f) return
        val ux = dx / len
        val uy = dy / len
        val head = 5f
        c.line(toX, toY, toX - ux * head - uy * head * 0.7f, toY - uy * head + ux * head * 0.7f, color, 1.8f)
        c.line(toX, toY, toX - ux * head + uy * head * 0.7f, toY - uy * head - ux * head * 0.7f, color, 1.8f)
    }

    /** The glyph that stands for a window's kind, used on a title bar with no app icon. */
    fun kindGlyph(c: Canvas2D, kind: WindowKind, x: Float, y: Float, size: Float, color: Int) {
        val r = size / 2f
        when (kind) {
            WindowKind.WEB -> {
                c.strokeCircle(x, y, r * 0.86f, color, 1.8f)
                c.fillPolygon(
                    floatArrayOf(x - r * 0.28f, y + r * 0.28f, x, y - r * 0.6f, x + r * 0.28f, y - r * 0.28f, x, y + r * 0.6f),
                    color
                )
            }
            WindowKind.VIDEO -> {
                c.fillPolygon(floatArrayOf(x - r * 0.45f, y - r * 0.62f, x + r * 0.66f, y, x - r * 0.45f, y + r * 0.62f), color)
            }
            WindowKind.APP -> {
                val d = r * 0.66f
                val gap = r * 0.16f
                for (dx in listOf(-1f, 1f)) {
                    for (dy in listOf(-1f, 1f)) {
                        val cx = x + dx * (d / 2f + gap / 2f)
                        val cy = y + dy * (d / 2f + gap / 2f)
                        c.fillRoundRect(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f, 1.6f, color)
                    }
                }
            }
        }
    }

    fun minimizeBar(c: Canvas2D, x: Float, y: Float, halfWidth: Float, color: Int) {
        c.fillRoundRect(x - halfWidth, y - 1.1f, x + halfWidth, y + 1.1f, 1.1f, color)
    }

    fun closeX(c: Canvas2D, x: Float, y: Float, r: Float, color: Int, width: Float = 1.9f) {
        c.line(x - r, y - r, x + r, y + r, color, width)
        c.line(x + r, y - r, x - r, y + r, color, width)
    }
}

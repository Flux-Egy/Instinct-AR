package ar.instinct.core

/**
 * Every number and colour the window chrome uses, in the reference frame's pixel space. This is the
 * one place a design pass changes: feat/look owns palette, type and spacing, and these names are
 * what it has to provide so the window system keeps its shape while the look changes.
 */
object ChromeTokens {
    /**
     * The two shapes the clips show, measured off full-resolution frames: the wide window at 07
     * 00:08 is 510 of 576 across (88 percent) and 285 tall, aspect about 1.8, and the phone-shaped
     * one at 07 00:05 is about 290 wide and half the frame tall because it holds a phone app.
     */
    const val WIDE_W = 500f
    const val WIDE_H = 285f
    const val TALL_W = 290f
    const val TALL_H = 500f
    const val WINDOW_DEFAULT_W = WIDE_W
    const val WINDOW_DEFAULT_H = WIDE_H
    const val MIN_WINDOW_W = 240f
    const val MIN_WINDOW_H = 180f

    /** Corner radius of a window surface, read off the light windows at 07 00:12. */
    const val WINDOW_RADIUS = 14f
    /** Soft shadow under a light window: offset and how dark it reads. */
    const val SHADOW_OFFSET = 3f
    const val SHADOW = 0x33000000

    /** Title bar: height, leading icon, title size, and the round window buttons at its end. */
    const val TITLE_H = 30f
    const val TITLE_ICON = 22f
    const val TITLE_ICON_GAP = 8f
    const val TITLE_TEXT = 15f
    const val WINDOW_BUTTON = 24f
    const val WINDOW_BUTTON_GAP = 4f

    /** The two slots a window exposes for a per-window strip and a per-window control bar. */
    const val TOP_SLOT_H = 26f
    const val BOTTOM_SLOT_H = 30f
    const val TAB_TEXT = 12f
    const val TAB_PAD = 10f

    /** The floating pill of round glyphs. */
    const val PILL_H = 36f
    const val PILL_GLYPH = 20f
    const val PILL_PITCH = 32f
    const val PILL_PAD = 14f
    const val PILL_GAP = 8f
    const val PILL_HIT = 24f

    /** The handle bar a dark-chrome window is dragged by, inside its bottom edge. */
    const val HANDLE_BAND = 16f

    /** Light chrome: the surface, the title strip, the ink, and the hairline between them. */
    const val LIGHT_SURFACE = 0xFFF4F4F6.toInt()
    const val LIGHT_TITLE = 0xFFFBFBFC.toInt()
    const val LIGHT_EDGE = 0x1F000000
    const val LIGHT_INK = 0xFF1B1B1F.toInt()
    const val LIGHT_INK_DIM = 0xFF6E6E76.toInt()

    /** How much of a window stays inside the frame when it is dragged to the edge. */
    const val KEEP_VISIBLE = 90f

    /**
     * The taskbar strip along the bottom of the room.
     *
     * 84 is the 60 px slot plus 12 px above and below, and the pitch is the same 72 the environment
     * menu already uses, so seven slots sit across the frame. The painted slot is narrower than its
     * pitch, which leaves the gap that makes two slots read as two.
     */
    const val TASKBAR_H = 84f
    const val TASKBAR_PITCH = 72f
    const val TASKBAR_SLOT_W = 64f
    const val TASKBAR_SLOT_H = 60f
    const val TASKBAR_GLYPH = 20f

    /**
     * The size a slot's numeral is set at, and the one label in the interface larger than any label the
     * theme holds.
     *
     * Measured on a 411 dp frame, as ink, against ١, which is the shortest of the numerals: the theme's
     * largest label gave 6.1 dp, where ١ is a bare stroke rather than a number; 20 reference px gave
     * 8.4 dp; 24 gave 9.5. A digit's ink is about 0.55 of its size, so 28 reference px is what clears
     * 10 dp with room to spare. It only ever sets a single digit, so it needs no room for a word.
     */
    const val TASKBAR_LABEL = 28f
}

/**
 * A window's chrome: the shape, the strip that drags it, the controls that close it and the floating
 * pill that drives it. Two styles implement it, because the reference is being read two ways:
 *
 * - [DarkPillChrome] is the literal reading of the clips: dark translucent chrome, the pill above the
 *   surface, a white handle bar to drag and a white corner bracket on the focused window.
 * - [LightBarChrome] is the desktop reading: a light window with a title bar, a leading icon and
 *   round window buttons at its end, and the pill floating below.
 *
 * Nothing outside this file knows which one is in use: painting and hit-testing both come from the
 * same instance, so a tap can never land where a glyph is not drawn.
 */
interface WindowChrome {
    val id: String
    val radius: Float
    /** Height of the strip at the top of the window that drags it; 0 when the style drags by a handle. */
    val titleBarHeight: Float
    val preferPillAbove: Boolean

    fun dragRect(w: Window): Frame2

    /** The control that closes the window, as a rectangle a finger can hit. */
    fun closeRect(w: Window): Frame2

    fun contentRect(w: Window): Frame2
    fun topSlotRect(w: Window): Frame2?
    fun bottomSlotRect(w: Window): Frame2?

    fun paint(c: Canvas2D, w: Window, focused: Boolean, glass: Boolean)

    // ---------------------------------------------------------------- pill geometry (shared)

    fun pillGlyphs(w: Window): List<PillIcon> = WindowActions.glyphs(w)

    fun pillWidth(w: Window): Float =
        2f * ChromeTokens.PILL_PAD + (pillGlyphs(w).size - 1).coerceAtLeast(1) * ChromeTokens.PILL_PITCH

    fun pillCenterY(w: Window): Float {
        val half = ChromeTokens.PILL_H / 2f
        val above = w.top - half - ChromeTokens.PILL_GAP
        val below = w.bottom + half + ChromeTokens.PILL_GAP
        val fitsAbove = above - half >= 2f
        val fitsBelow = below + half <= Spec.REF_H - 2f
        return when {
            preferPillAbove && fitsAbove -> above
            !preferPillAbove && fitsBelow -> below
            fitsAbove -> above
            fitsBelow -> below
            else -> below
        }
    }

    fun pillRect(w: Window): Frame2 {
        val halfW = pillWidth(w) / 2f
        val halfH = ChromeTokens.PILL_H / 2f
        val cy = pillCenterY(w)
        return Frame2(w.centerX - halfW, cy - halfH, w.centerX + halfW, cy + halfH)
    }

    fun pillGlyphCenter(w: Window, index: Int): Pair<Float, Float> {
        val left = pillRect(w).left + ChromeTokens.PILL_PAD
        return (left + index * ChromeTokens.PILL_PITCH) to pillCenterY(w)
    }

    /** Paints the pill of round glyphs, in the material this chrome style uses. */
    fun drawPill(c: Canvas2D, w: Window, glass: Boolean) {
        val rect = pillRect(w)
        val glyphs = pillGlyphs(w)
        Glass.surface(c, rect.left, rect.top, rect.right, rect.bottom, ChromeTokens.PILL_H / 2f, glass)
        glyphs.forEachIndexed { index, icon ->
            val (gx, gy) = pillGlyphCenter(w, index)
            Glyphs.pillIcon(c, icon, gx, gy, ChromeTokens.PILL_GLYPH)
        }
    }

}

/** Shared slot maths: a strip at the top and a control bar at the bottom, carved out of the window. */
internal object WindowSlots {
    fun contentRect(w: Window, top: Float, bottom: Float): Frame2 =
        Frame2(w.left + 1f, top, w.right - 1f, bottom)

    fun topSlot(w: Window, top: Float): Frame2? =
        if (w.tabs.isEmpty()) null
        else Frame2(w.left + 1f, top, w.right - 1f, top + ChromeTokens.TOP_SLOT_H)

    fun bottomSlot(w: Window, bottom: Float): Frame2? =
        if (!w.controlBar) null
        else Frame2(w.left + 1f, bottom - ChromeTokens.BOTTOM_SLOT_H, w.right - 1f, bottom)
}

/**
 * The literal reading of the clips: the window is the reference's panel. A dark translucent pill of
 * round glyphs floats above it, a white handle bar inside the bottom edge drags it, and the focused
 * window carries the white corner bracket at 03 00:15.
 */
object DarkPillChrome : WindowChrome {
    override val id = "dark-pill"
    override val radius = Spec.PANEL_RADIUS
    override val titleBarHeight = 0f
    override val preferPillAbove = true

    override fun dragRect(w: Window): Frame2 = Frame2(
        w.centerX - Spec.HANDLE_W / 2f - 14f,
        w.bottom - ChromeTokens.HANDLE_BAND,
        w.centerX + Spec.HANDLE_W / 2f + 14f,
        w.bottom + 6f
    )

    override fun closeRect(w: Window): Frame2 {
        val glyphs = pillGlyphs(w)
        val (x, y) = pillGlyphCenter(w, glyphs.size - 1)
        return Frame2(x - 14f, y - 14f, x + 14f, y + 14f)
    }

    override fun contentRect(w: Window): Frame2 {
        var top = w.top + 4f
        topSlotRect(w)?.let { top = it.bottom }
        var bottom = w.bottom - ChromeTokens.HANDLE_BAND
        bottomSlotRect(w)?.let { bottom = it.top }
        return WindowSlots.contentRect(w, top, bottom)
    }

    override fun topSlotRect(w: Window): Frame2? = WindowSlots.topSlot(w, w.top + 4f)

    override fun bottomSlotRect(w: Window): Frame2? =
        WindowSlots.bottomSlot(w, w.bottom - ChromeTokens.HANDLE_BAND)

    override fun paint(c: Canvas2D, w: Window, focused: Boolean, glass: Boolean) {
        val alpha = if (focused) 1f else 0.85f
        c.fillRoundRect(w.left, w.top, w.right, w.bottom, radius, alphaOf(contentFill(w.kind), alpha))
        c.strokeRoundRect(w.left, w.top, w.right, w.bottom, radius, alphaOf(Palette.CONTENT_EDGE, alpha), 1.2f)
        if (!focused) {
            c.fillRoundRect(w.left, w.top, w.right, w.bottom, radius, Palette.UNFOCUSED_SCRIM)
        }
        topSlotRect(w)?.let { drawTabStrip(c, w, it, Palette.GLYPH, Palette.GLYPH_DIM, alpha) }
        bottomSlotRect(w)?.let { drawControlBar(c, it, Palette.GLYPH, alpha) }
        // The handle bar is the drag affordance, drawn inside the bottom edge as at 01 00:22.
        val hy = w.bottom - Spec.HANDLE_H
        c.fillRoundRect(
            w.centerX - Spec.HANDLE_W / 2f, hy - Spec.HANDLE_H / 2f,
            w.centerX + Spec.HANDLE_W / 2f, hy + Spec.HANDLE_H / 2f,
            Spec.HANDLE_H / 2f, alphaOf(Palette.BAR_IDLE, 0.95f)
        )
        if (focused) {
            val arm = Spec.BRACKET_ARM
            val x = w.right + 6f
            val y = w.bottom + 6f
            c.polyline(floatArrayOf(x - arm, y, x, y, x, y - arm), Palette.SELECTION, Spec.BRACKET_STROKE)
        }
        drawPill(c, w, glass)
    }
}

/**
 * The desktop reading: a light window with a title bar. The title bar is the drag strip, it carries
 * the app's icon and name at the leading edge, and round window buttons at the trailing edge. The
 * pill of round glyphs floats below the window, as it does under the light window at 07 00:06.
 */
object LightBarChrome : WindowChrome {
    override val id = "light-bar"
    override val radius = ChromeTokens.WINDOW_RADIUS
    override val titleBarHeight = ChromeTokens.TITLE_H
    override val preferPillAbove = false

    override fun dragRect(w: Window): Frame2 =
        Frame2(w.left, w.top, w.right, w.top + ChromeTokens.TITLE_H)

    override fun closeRect(w: Window): Frame2 {
        val cx = w.right - ChromeTokens.WINDOW_BUTTON / 2f - 6f
        val cy = w.top + ChromeTokens.TITLE_H / 2f
        val r = ChromeTokens.WINDOW_BUTTON / 2f + 4f
        return Frame2(cx - r, cy - r, cx + r, cy + r)
    }

    override fun contentRect(w: Window): Frame2 {
        var top = w.top + ChromeTokens.TITLE_H
        val slot = WindowSlots.topSlot(w, top)
        if (slot != null) top = slot.bottom
        val bottom = if (w.controlBar) w.bottom - ChromeTokens.BOTTOM_SLOT_H else w.bottom
        return WindowSlots.contentRect(w, top, bottom)
    }

    override fun topSlotRect(w: Window): Frame2? =
        WindowSlots.topSlot(w, w.top + ChromeTokens.TITLE_H)

    override fun bottomSlotRect(w: Window): Frame2? =
        if (!w.controlBar) null else WindowSlots.bottomSlot(w, w.bottom)

    override fun paint(c: Canvas2D, w: Window, focused: Boolean, glass: Boolean) {
        val alpha = if (focused) 1f else 0.92f
        // Soft shadow first, so the light surface separates from a bright room.
        c.fillRoundRect(
            w.left - 1f, w.top + ChromeTokens.SHADOW_OFFSET - 1f,
            w.right + 1f, w.bottom + ChromeTokens.SHADOW_OFFSET + 2f,
            radius + 1f, ChromeTokens.SHADOW
        )
        c.fillRoundRect(w.left, w.top, w.right, w.bottom, radius, ChromeTokens.LIGHT_TITLE)
        // Square off the bottom of the title strip so the bar reads as a bar, not a rounded card.
        c.fillRoundRect(
            w.left + 1f, w.top + ChromeTokens.TITLE_H - radius,
            w.right - 1f, w.top + ChromeTokens.TITLE_H, 0f, ChromeTokens.LIGHT_TITLE
        )
        val content = contentRect(w)
        // The content is a square rectangle, so it is clipped to the window's rounded shape: without
        // this the fill shows past the bottom corners and the window looks like it has a step in it.
        c.save()
        c.clipRoundRect(w.left, w.top, w.right, w.bottom, radius)
        c.fillRoundRect(content.left, content.top, content.right, content.bottom, 0f, alphaOf(contentFill(w.kind), alpha))
        c.restore()
        c.strokeRoundRect(w.left, w.top, w.right, w.bottom, radius, ChromeTokens.LIGHT_EDGE, 1f)
        c.fillRoundRect(w.left + 8f, w.top + ChromeTokens.TITLE_H, w.right - 8f, w.top + ChromeTokens.TITLE_H + 1f, 0.5f, ChromeTokens.LIGHT_EDGE)
        if (!focused) {
            c.fillRoundRect(w.left, w.top, w.right, w.bottom, radius, 0x14000000)
        }
        drawTitle(c, w, alpha)
        topSlotRect(w)?.let { drawTabStrip(c, w, it, ChromeTokens.LIGHT_INK, ChromeTokens.LIGHT_INK_DIM, alpha) }
        bottomSlotRect(w)?.let { drawControlBar(c, it, ChromeTokens.LIGHT_INK, alpha) }
        drawPill(c, w, glass)
    }

    private fun drawTitle(c: Canvas2D, w: Window, alpha: Float) {
        val cy = w.top + ChromeTokens.TITLE_H / 2f
        val iconX = w.left + 8f + ChromeTokens.TITLE_ICON / 2f
        val packageName = w.packageName
        val drewIcon = packageName != null && c.drawPackageIcon(packageName, iconX, cy, ChromeTokens.TITLE_ICON / 2f)
        if (!drewIcon) {
            c.fillRoundRect(
                iconX - ChromeTokens.TITLE_ICON / 2f, cy - ChromeTokens.TITLE_ICON / 2f,
                iconX + ChromeTokens.TITLE_ICON / 2f, cy + ChromeTokens.TITLE_ICON / 2f,
                5f, alphaOf(ChromeTokens.LIGHT_INK, 0.10f * alpha)
            )
            Glyphs.kindGlyph(c, w.kind, iconX, cy, ChromeTokens.TITLE_ICON * 0.62f, alphaOf(ChromeTokens.LIGHT_INK, alpha))
        }
        // Window buttons at the trailing edge: minimize, then close.
        val closeX = w.right - ChromeTokens.WINDOW_BUTTON / 2f - 6f
        val minX = closeX - ChromeTokens.WINDOW_BUTTON - ChromeTokens.WINDOW_BUTTON_GAP
        c.fillCircle(minX, cy, ChromeTokens.WINDOW_BUTTON / 2f, alphaOf(0x11000000, alpha))
        Glyphs.minimizeBar(c, minX, cy, 5f, alphaOf(ChromeTokens.LIGHT_INK, alpha))
        c.fillCircle(closeX, cy, ChromeTokens.WINDOW_BUTTON / 2f, alphaOf(0x11000000, alpha))
        Glyphs.closeX(c, closeX, cy, 4.6f, alphaOf(Palette.DANGER, alpha))
        // The name sits after the icon, so the eye reads icon then name.
        val textLeft = iconX + ChromeTokens.TITLE_ICON / 2f + ChromeTokens.TITLE_ICON_GAP
        val textRight = minX - ChromeTokens.WINDOW_BUTTON / 2f - 6f
        val label = w.title.ifEmpty { w.kindLabel }
        val room = textRight - textLeft
        if (room > 24f) {
            c.save()
            c.clipRoundRect(textLeft, w.top, textRight, w.top + ChromeTokens.TITLE_H, 2f)
            c.text(label, textLeft, cy + ChromeTokens.TITLE_TEXT * 0.36f, ChromeTokens.TITLE_TEXT, alphaOf(ChromeTokens.LIGHT_INK, alpha), TextAlign.LEFT)
            c.restore()
        }
    }
}

// ---------------------------------------------------------------- shared chrome pieces

private fun contentFill(kind: WindowKind): Int = when (kind) {
    WindowKind.WEB -> Palette.CONTENT_WHITE
    WindowKind.VIDEO -> 0xFF101014.toInt()
    WindowKind.APP -> 0xFFE9E9EE.toInt()
}

private fun alphaOf(color: Int, alpha: Float): Int {
    val a = ((color ushr 24) and 0xFF) * alpha.coerceIn(0f, 1f)
    return (a.toInt() shl 24) or (color and 0x00FFFFFF)
}

private fun drawTabStrip(c: Canvas2D, w: Window, rect: Frame2, ink: Int, dimInk: Int, alpha: Float) {
    var x = rect.left + ChromeTokens.TAB_PAD
    val cy = rect.centerY
    w.tabs.forEachIndexed { index, label ->
        val selected = index == w.selectedTab
        val size = ChromeTokens.TAB_TEXT
        val width = c.measureText(label, size) + 16f
        if (x + width > rect.right - ChromeTokens.TAB_PAD) return
        if (selected) {
            c.fillRoundRect(x, cy - 10f, x + width, cy + 10f, 8f, alphaOf(ink, 0.10f * alpha))
        }
        c.text(label, x + width / 2f, cy + size * 0.36f, size, alphaOf(if (selected) ink else dimInk, alpha), TextAlign.CENTER)
        x += width + 6f
    }
}

private fun drawControlBar(c: Canvas2D, rect: Frame2, ink: Int, alpha: Float) {
    val cy = rect.centerY
    val radius = 4f
    for (i in 0 until 3) {
        val cx = rect.left + 22f + i * 34f
        c.fillCircle(cx, cy, radius, alphaOf(ink, 0.55f * alpha))
    }
}

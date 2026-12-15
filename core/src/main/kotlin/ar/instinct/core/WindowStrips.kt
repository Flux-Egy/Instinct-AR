package ar.instinct.core

/**
 * The two strips a window can carry: the tab strip in the top slot and the control bar in the
 * bottom slot.
 *
 * Both are drawn here and hit here, from the same numbers, so a finger can never land on a tab that
 * was not drawn. Tab widths are equal and fixed, the way a browser makes them, which also means the
 * geometry needs no text measurement: hit testing works on the phone and in the preview alike.
 *
 * This file owns what is inside the two slots. The window's shape, its title bar, its buttons and
 * its floating pill belong to [WindowChrome].
 */
object WindowStrips {

    private const val TAB_H = 20f
    private const val TAB_GAP = 4f
    private const val TAB_W = 86f
    private const val TAB_W_MIN = 44f
    private const val TAB_DOT = 4.4f
    private const val NEW_TAB = 22f
    private const val GLYPH_PITCH = 30f

    /** Returned by [hitTab] for the new-tab control. */
    const val NEW_TAB_INDEX = -1

    /** One tab as it is drawn: its rectangle, its label and whether it is the selected one. */
    data class TabBox(val index: Int, val frame: Frame2, val label: String, val selected: Boolean)

    private fun tabWidth(count: Int, rect: Frame2): Float {
        if (count <= 0) return TAB_W
        val room = rect.width - 2f * ChromeTokens.TAB_PAD - NEW_TAB - TAB_GAP
        val fit = (room - (count - 1) * TAB_GAP) / count
        return fit.coerceIn(TAB_W_MIN, TAB_W)
    }

    /** Where each tab sits inside the slot, left to right, plus the new-tab control. */
    fun tabs(w: Window, rect: Frame2): List<TabBox> {
        if (w.tabs.isEmpty()) return emptyList()
        val width = tabWidth(w.tabs.size, rect)
        val boxes = ArrayList<TabBox>(w.tabs.size)
        var x = rect.left + ChromeTokens.TAB_PAD
        val limit = rect.right - ChromeTokens.TAB_PAD
        w.tabs.forEachIndexed { index, label ->
            // A tab that does not fit is not drawn, and therefore cannot be tapped: the strip stops
            // at the edge instead of shrinking every label to a letter.
            if (x + width > limit) return@forEachIndexed
            boxes.add(
                TabBox(
                    index = index,
                    frame = Frame2(x, rect.centerY - TAB_H / 2f, x + width, rect.centerY + TAB_H / 2f),
                    label = label,
                    selected = index == w.selectedTab
                )
            )
            x += width + TAB_GAP
        }
        return boxes
    }

    /** The new-tab control, only when there is room after the last tab. */
    fun newTabFrame(w: Window, rect: Frame2): Frame2? {
        val boxes = tabs(w, rect)
        val x = (boxes.lastOrNull()?.frame?.right ?: (rect.left + ChromeTokens.TAB_PAD)) + TAB_GAP
        if (x + NEW_TAB > rect.right - ChromeTokens.TAB_PAD) return null
        return Frame2(x, rect.centerY - TAB_H / 2f, x + NEW_TAB, rect.centerY + TAB_H / 2f)
    }

    /** What a tap inside the strip means: a tab index, [NEW_TAB_INDEX], or null for empty strip. */
    fun hitTab(w: Window, rect: Frame2, x: Float, y: Float): Int? {
        if (!rect.contains(x, y)) return null
        tabs(w, rect).forEach { box ->
            if (box.frame.contains(x, y)) return box.index
        }
        val newTab = newTabFrame(w, rect)
        if (newTab != null && newTab.contains(x, y)) return NEW_TAB_INDEX
        return null
    }

    /** True when the tap is on the close cross of the selected tab rather than on the tab itself. */
    fun hitTabClose(w: Window, rect: Frame2, x: Float, y: Float): Boolean {
        val cross = tabCloseFrame(w, rect) ?: return false
        return cross.contains(x, y, pad = 4f)
    }

    /**
     * The close cross of the selected tab, so the one hit test can name it as a target of its own
     * rather than a tap inside the tab it closes.
     */
    fun tabCloseFrame(w: Window, rect: Frame2): Frame2? {
        val box = tabs(w, rect).firstOrNull { it.selected } ?: return null
        return crossFrame(box)
    }

    private fun crossFrame(box: TabBox): Frame2 {
        val r = 5f
        val cx = box.frame.right - 9f
        val cy = box.frame.centerY
        return Frame2(cx - r, cy - r, cx + r, cy + r)
    }

    /**
     * Draws the strip: a dot and a label per tab, the selected one on a raised surface with its
     * close cross, and a plus at the end. Everything is clipped to the slot, so a long Arabic label
     * cannot spill onto the page below.
     */
    fun paintTabs(c: Canvas2D, w: Window, rect: Frame2, ink: Int, dimInk: Int, surface: Int, alpha: Float) {
        val boxes = tabs(w, rect)
        c.save()
        c.clipRoundRect(rect.left, rect.top, rect.right, rect.bottom, 6f)
        boxes.forEach { box ->
            if (box.selected) {
                c.fillRoundRect(
                    box.frame.left, box.frame.top, box.frame.right, box.frame.bottom, 7f,
                    alphaOf(surface, alpha)
                )
            }
            val cy = box.frame.centerY
            val dotX = box.frame.left + 10f
            c.fillCircle(dotX, cy, TAB_DOT, alphaOf(if (box.selected) ink else dimInk, 0.55f * alpha))
            val textLeft = dotX + TAB_DOT + 6f
            val textRight = box.frame.right - if (box.selected) 16f else 8f
            if (textRight > textLeft) {
                c.save()
                c.clipRoundRect(textLeft, box.frame.top, textRight, box.frame.bottom, 4f)
                c.text(
                    box.label, textLeft, cy + ChromeTokens.TAB_TEXT * 0.36f, ChromeTokens.TAB_TEXT,
                    alphaOf(if (box.selected) ink else dimInk, alpha), TextAlign.LEFT
                )
                c.restore()
            }
            if (box.selected) {
                val cross = crossFrame(box)
                Glyphs.closeX(c, cross.centerX, cross.centerY, 3.4f, alphaOf(dimInk, alpha))
            }
        }
        newTabFrame(w, rect)?.let { frame ->
            val cy = frame.centerY
            c.fillRoundRect(frame.left, frame.top, frame.right, frame.bottom, 7f, alphaOf(ink, 0.06f * alpha))
            c.line(frame.centerX - 4f, cy, frame.centerX + 4f, cy, alphaOf(ink, 0.75f * alpha), 1.6f)
            c.line(frame.centerX, cy - 4f, frame.centerX, cy + 4f, alphaOf(ink, 0.75f * alpha), 1.6f)
        }
        c.restore()
    }

    // ------------------------------------------------------------------ control bar

    /** The glyph list a window's control bar carries. A clip gets transport controls; a page none. */
    fun controlGlyphs(w: Window): List<PillIcon> {
        if (w.kind != WindowKind.VIDEO) return emptyList()
        return listOf(
            PillIcon.REWIND,
            if (w.playing) PillIcon.PAUSE else PillIcon.PLAY,
            PillIcon.FORWARD,
            if (w.muted) PillIcon.MUTE else PillIcon.VOLUME
        )
    }

    /** Where one control glyph sits in the bottom slot. */
    fun controlGlyphCenter(rect: Frame2, index: Int): Pair<Float, Float> {
        val start = rect.left + ChromeTokens.TAB_PAD + 12f
        return (start + index * GLYPH_PITCH) to rect.centerY
    }

    /** The track the progress knob runs along, between the glyphs and the trailing edge. */
    fun trackFrame(w: Window, rect: Frame2): Frame2 {
        val glyphs = controlGlyphs(w)
        val left = controlGlyphCenter(rect, glyphs.size).first + 12f
        val right = rect.right - ChromeTokens.TAB_PAD - 8f
        val h = 4f
        return Frame2(left, rect.centerY - h / 2f, kotlin.math.max(left + 12f, right), rect.centerY + h / 2f)
    }

    /** The glyph a tap in the control bar lands on, or null. */
    fun hitControl(w: Window, rect: Frame2, x: Float, y: Float): PillIcon? {
        if (!rect.contains(x, y)) return null
        controlGlyphs(w).forEachIndexed { index, icon ->
            val (gx, gy) = controlGlyphCenter(rect, index)
            val dx = x - gx
            val dy = y - gy
            if (dx * dx + dy * dy <= ChromeTokens.PILL_HIT * ChromeTokens.PILL_HIT) return icon
        }
        return null
    }

    /** The fraction of the clip a tap on the track asks for, or null when the tap is not on it. */
    fun hitTrack(w: Window, rect: Frame2, x: Float, y: Float): Float? {
        if (controlGlyphs(w).isEmpty()) return null
        if (!rect.contains(x, y)) return null
        val track = trackFrame(w, rect)
        if (x < track.left - 8f || x > track.right + 8f) return null
        val fraction = (x - track.left) / kotlin.math.max(1f, track.width)
        return fraction.coerceIn(0f, 1f)
    }

    /**
     * Draws the control bar: transport glyphs at the leading edge and a progress track with its knob
     * at the trailing edge, in the ink the chrome style asked for.
     */
    fun paintControlBar(c: Canvas2D, w: Window, rect: Frame2, ink: Int, alpha: Float) {
        val glyphs = controlGlyphs(w)
        if (glyphs.isEmpty()) return
        c.save()
        c.clipRoundRect(rect.left, rect.top, rect.right, rect.bottom, 6f)
        glyphs.forEachIndexed { index, icon ->
            val (gx, gy) = controlGlyphCenter(rect, index)
            controlGlyph(c, icon, gx, gy, 11f, alphaOf(ink, alpha))
        }
        val track = trackFrame(w, rect)
        c.fillRoundRect(track.left, track.top, track.right, track.bottom, track.height / 2f, alphaOf(ink, 0.18f * alpha))
        val progress = w.progress.coerceIn(0f, 1f)
        if (progress > 0f) {
            c.fillRoundRect(
                track.left, track.top, track.left + track.width * progress, track.bottom,
                track.height / 2f, alphaOf(ink, 0.75f * alpha)
            )
        }
        c.fillCircle(track.left + track.width * progress, track.centerY, 5.5f, alphaOf(ink, alpha))
        c.restore()
    }

    /**
     * The transport glyphs, drawn in the ink of the chrome rather than as the pill's filled discs:
     * the reference's media window carries small monochrome controls along its bottom edge.
     */
    private fun controlGlyph(c: Canvas2D, icon: PillIcon, x: Float, y: Float, size: Float, color: Int) {
        when (icon) {
            PillIcon.PLAY -> c.fillPolygon(
                floatArrayOf(x - size * 0.32f, y - size * 0.46f, x + size * 0.44f, y, x - size * 0.32f, y + size * 0.46f),
                color
            )
            PillIcon.PAUSE -> {
                c.fillRoundRect(x - size * 0.30f, y - size * 0.44f, x - size * 0.10f, y + size * 0.44f, 1.2f, color)
                c.fillRoundRect(x + size * 0.10f, y - size * 0.44f, x + size * 0.30f, y + size * 0.44f, 1.2f, color)
            }
            PillIcon.REWIND -> {
                chevron(c, x - size * 0.06f, y, size * 0.42f, color, -1f)
                chevron(c, x - size * 0.52f, y, size * 0.42f, color, -1f)
            }
            PillIcon.FORWARD -> {
                chevron(c, x + size * 0.06f, y, size * 0.42f, color, 1f)
                chevron(c, x + size * 0.52f, y, size * 0.42f, color, 1f)
            }
            PillIcon.VOLUME, PillIcon.MUTE -> {
                c.fillPolygon(
                    floatArrayOf(
                        x - size * 0.44f, y - size * 0.16f,
                        x - size * 0.20f, y - size * 0.16f,
                        x + size * 0.04f, y - size * 0.44f,
                        x + size * 0.04f, y + size * 0.44f,
                        x - size * 0.20f, y + size * 0.16f,
                        x - size * 0.44f, y + size * 0.16f
                    ),
                    color
                )
                if (icon == PillIcon.MUTE) {
                    c.line(x + size * 0.22f, y - size * 0.28f, x + size * 0.56f, y + size * 0.28f, color, 1.6f)
                    c.line(x + size * 0.56f, y - size * 0.28f, x + size * 0.22f, y + size * 0.28f, color, 1.6f)
                } else {
                    c.line(x + size * 0.22f, y - size * 0.22f, x + size * 0.42f, y - size * 0.05f, color, 1.4f)
                    c.line(x + size * 0.42f, y - size * 0.05f, x + size * 0.22f, y + size * 0.22f, color, 1.4f)
                }
            }
            else -> Unit
        }
    }

    private fun chevron(c: Canvas2D, x: Float, y: Float, size: Float, color: Int, direction: Float) {
        c.polyline(
            floatArrayOf(
                x - direction * size * 0.5f, y - size * 0.5f,
                x + direction * size * 0.5f, y,
                x - direction * size * 0.5f, y + size * 0.5f
            ),
            color,
            1.8f
        )
    }

    private fun alphaOf(color: Int, alpha: Float): Int {
        val a = ((color ushr 24) and 0xFF) * alpha.coerceIn(0f, 1f)
        return (a.toInt() shl 24) or (color and 0x00FFFFFF)
    }
}

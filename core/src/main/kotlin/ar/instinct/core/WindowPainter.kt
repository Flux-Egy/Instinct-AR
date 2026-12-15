package ar.instinct.core

/** What a tap on a window hit. */
enum class WindowPart { PILL_GLYPH, CLOSE, DRAG, BODY }

data class WindowHit(val window: Window, val part: WindowPart, val glyph: PillIcon? = null)

/**
 * Paints the desktop's windows and answers what a tap on one means. Both answers come from the same
 * [WindowChrome], so the glyph a finger lands on is the glyph that was drawn there.
 */
object WindowPainter {

    fun paint(c: Canvas2D, desktop: Desktop, chrome: WindowChrome, glass: Boolean = true) {
        for (w in desktop.visible()) chrome.paint(c, w, desktop.isFocused(w.id), glass)
    }

    /** The topmost window under the point, counting its floating pill as part of it. */
    fun hit(desktop: Desktop, chrome: WindowChrome, x: Float, y: Float): Window? =
        desktop.visible().asReversed().firstOrNull { w ->
            w.frame.contains(x, y, pad = 2f) || chrome.pillRect(w).contains(x, y, pad = 6f)
        }

    /**
     * Resolves a tap into the part of the window it acts on. Order matters: a control wins over the
     * strip it sits in, so the close button is never read as a drag.
     */
    fun resolve(desktop: Desktop, chrome: WindowChrome, x: Float, y: Float): WindowHit? {
        val w = hit(desktop, chrome, x, y) ?: return null
        val glyphIndex = chrome.pillHit(w, x, y)
        val glyphs = chrome.pillGlyphs(w)
        if (glyphIndex != null && glyphIndex in glyphs.indices) {
            return WindowHit(w, WindowPart.PILL_GLYPH, glyphs[glyphIndex])
        }
        return when {
            chrome.closeRect(w).contains(x, y) -> WindowHit(w, WindowPart.CLOSE)
            chrome.dragRect(w).contains(x, y, pad = 6f) -> WindowHit(w, WindowPart.DRAG)
            w.frame.contains(x, y) -> WindowHit(w, WindowPart.BODY)
            else -> null
        }
    }

    /** The window whose content area holds the point, which is where a real content view belongs. */
    fun contentAt(desktop: Desktop, chrome: WindowChrome, x: Float, y: Float): Window? =
        desktop.visible().asReversed().firstOrNull { chrome.contentRect(it).contains(x, y) }
}

package ar.instinct.core

/**
 * Paints the desktop's windows.
 *
 * It draws and nothing else. What a tap on a window means is answered in one place, [Touch], so the
 * glyph a finger lands on and the glyph that was drawn there come from the same chrome geometry, and
 * there is no second hit test that can drift away from the first.
 */
object WindowPainter {

    fun paint(c: Canvas2D, desktop: Desktop, chrome: WindowChrome, glass: Boolean = true) {
        for (w in desktop.visible()) chrome.paint(c, w, desktop.isFocused(w.id), glass)
    }
}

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
        for (w in desktop.visible()) {
            // The window is drawn on its own plane, so a turned window's chrome leans with the page
            // inside it instead of standing flat behind a leaning page.
            val projected = c.pushWindowTransform(w.left, w.top, w.width, w.height, w.tiltDeg)
            chrome.paint(c, w, desktop.isFocused(w.id), glass)
            if (projected) c.restore()
        }
    }
}

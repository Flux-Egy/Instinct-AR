package ar.instinct.core

/** What a tap on a window hit. */
enum class WindowPart { PILL_GLYPH, CLOSE, DRAG, BODY, TAB, TAB_CLOSE, CONTROL, TRACK }

data class WindowHit(
    val window: Window,
    val part: WindowPart,
    val glyph: PillIcon? = null,
    /** Which tab, or [WindowStrips.NEW_TAB_INDEX] for the new-tab control. */
    val tabIndex: Int? = null,
    /** Where along the control bar's track a tap landed, as a fraction of the clip. */
    val fraction: Float? = null
)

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
        // The strips come before the drag strip and the body: a tab is a control, not a place to
        // start dragging the window by, and the same numbers draw them and answer for them.
        chrome.topSlotRect(w)?.let { slot ->
            if (slot.contains(x, y)) {
                if (WindowStrips.hitTabClose(w, slot, x, y)) return WindowHit(w, WindowPart.TAB_CLOSE)
                val tab = WindowStrips.hitTab(w, slot, x, y)
                if (tab != null) return WindowHit(w, WindowPart.TAB, tabIndex = tab)
            }
        }
        chrome.bottomSlotRect(w)?.let { slot ->
            if (slot.contains(x, y)) {
                val glyph = WindowStrips.hitControl(w, slot, x, y)
                if (glyph != null) return WindowHit(w, WindowPart.CONTROL, glyph = glyph)
                val fraction = WindowStrips.hitTrack(w, slot, x, y)
                if (fraction != null) return WindowHit(w, WindowPart.TRACK, fraction = fraction)
            }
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

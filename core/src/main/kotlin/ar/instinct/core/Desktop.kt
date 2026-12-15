package ar.instinct.core

/** A rectangle in the reference frame's pixel space (576 x 1024, see [Spec]). */
data class Frame2(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, pad: Float = 0f): Boolean =
        x >= left - pad && x <= right + pad && y >= top - pad && y <= bottom + pad

    fun inset(dx: Float, dy: Float): Frame2 = Frame2(left + dx, top + dy, right - dx, bottom - dy)

    /** Same frame with a new top edge, used to carve a title bar off the content area. */
    fun withTop(newTop: Float): Frame2 = Frame2(left, newTop, right, bottom)

    /** Same frame with a new bottom edge, used to carve a control bar off the content area. */
    fun withBottom(newBottom: Float): Frame2 = Frame2(left, top, right, newBottom)
}

/**
 * The two window shapes in the reference: a wide window for a page, a grid or a video, and a
 * phone-shaped one for an app that is portrait by nature. The shape is geometry only; [WindowKind]
 * stays the content.
 */
enum class WindowShape(val width: Float, val height: Float) {
    WIDE(ChromeTokens.WIDE_W, ChromeTokens.WIDE_H),
    TALL(ChromeTokens.TALL_W, ChromeTokens.TALL_H)
}

enum class WindowKind {
    /** A page: the app composites a real WebView inside [WindowChrome.contentRect]. */
    WEB,
    /** A clip: the app composites the video view inside the content rect. */
    VIDEO,
    /** Any other app: the window is a container and its content is whatever the app draws. */
    APP
}

/**
 * One window on the spatial desktop. Windows are the container the reference calls a panel: a
 * rounded surface that hosts content, with chrome around it.
 *
 * Coordinates are reference-frame pixels, like [Panel]. Z-order is the whole of focus: the window
 * with the highest [z] among the visible ones is the focused window, so there is no `focused` flag
 * that can disagree with the stacking order.
 */
data class Window(
    val id: String,
    val kind: WindowKind,
    val title: String,
    val centerX: Float,
    val centerY: Float,
    val width: Float = ChromeTokens.WINDOW_DEFAULT_W,
    val height: Float = ChromeTokens.WINDOW_DEFAULT_H,
    /** Which of the two shapes this window wears. Geometry only, never content. */
    val shape: WindowShape = if (width > height) WindowShape.WIDE else WindowShape.TALL,
    val z: Int = 0,
    val minimized: Boolean = false,
    /**
     * The app this window belongs to. Opening the same app again brings this window forward instead
     * of stacking a second copy, and it is the identity the taskbar will list.
     */
    val appId: String = id,
    /** Set when the app should show a real page inside this window. */
    val contentUrl: String? = null,
    /** Set when the window belongs to a package on the device, so its real icon can be drawn. */
    val packageName: String? = null,
    /**
     * How far this window is turned away from the viewer, in degrees. Zero draws it flat, which is what
     * a test or a capture that wants no perspective asks for; the app sets [Spec.WINDOW_TILT_DEG] on
     * every window it opens.
     */
    val tiltDeg: Float = 0f,
    /** Top slot: a per-window strip such as a browser's tab titles. Empty means no strip. */
    val tabs: List<String> = emptyList(),
    val selectedTab: Int = 0,
    /** Bottom slot: a per-window control bar, as the media window carries at 07 00:06. */
    val controlBar: Boolean = false,
    val playing: Boolean = true,
    val muted: Boolean = false,
    val progress: Float = 0f
) {
    val left: Float get() = centerX - width / 2f
    val top: Float get() = centerY - height / 2f
    val right: Float get() = centerX + width / 2f
    val bottom: Float get() = centerY + height / 2f
    val frame: Frame2 get() = Frame2(left, top, right, bottom)

    /** Arabic label for the window's kind, used on the title bar when there is no app name. */
    val kindLabel: String
        get() = when (kind) {
            WindowKind.WEB -> "متصفح"
            WindowKind.VIDEO -> "فيديو"
            WindowKind.APP -> "تطبيق"
        }
}

/**
 * The set of windows open on the desktop. Every operation is pure and returns a new desktop, so the
 * behaviour that matters (which window is in front, what closes next) is unit-testable without a
 * screen, a canvas or a gesture.
 */
data class Desktop(val windows: List<Window> = emptyList()) {

    fun byId(id: String): Window? = windows.firstOrNull { it.id == id }

    /** Windows that are on screen, back to front. */
    fun visible(): List<Window> = windows.filter { !it.minimized }.sortedBy { it.z }

    fun focused(): Window? = visible().lastOrNull()

    fun isFocused(id: String): Boolean = focused()?.id == id

    fun isEmpty(): Boolean = windows.isEmpty()

    private fun topZ(): Int = windows.maxOfOrNull { it.z } ?: 0

    /**
     * Opens [window] in front. If the same app already has a window on screen it is brought forward
     * instead of a second copy appearing, and the existing window's geometry and content are kept.
     */
    fun open(window: Window): Desktop {
        val sameApp = windows.firstOrNull { it.appId == window.appId }
        if (sameApp != null) return restore(sameApp.id)
        return Desktop(windows + window.copy(z = topZ() + 1, minimized = false))
    }

    /** Brings a window to the front. This is what a tap on a window means. */
    fun raise(id: String): Desktop = update(id) { it.copy(z = topZ() + 1, minimized = false) }

    fun close(id: String): Desktop = Desktop(windows.filterNot { it.id == id })

    /** Takes the window off the desktop but keeps it, so it can be restored to where it was. */
    fun minimize(id: String): Desktop = update(id) { it.copy(minimized = true) }

    fun restore(id: String): Desktop = update(id) { it.copy(minimized = false, z = topZ() + 1) }

    fun minimized(): List<Window> = windows.filter { it.minimized }.sortedBy { it.z }

    fun update(id: String, transform: (Window) -> Window): Desktop =
        Desktop(windows.map { if (it.id == id) transform(it) else it })

    /**
     * Moves a window by a delta, clamped so the window never leaves the frame completely: at least
     * [ChromeTokens.KEEP_VISIBLE] of it stays inside horizontally and its top edge stays on screen,
     * so there is always something to grab.
     */
    fun moveBy(id: String, dx: Float, dy: Float): Desktop = update(id) { w ->
        w.copy(centerX = clampX(w, w.centerX + dx), centerY = clampY(w, w.centerY + dy))
    }

    /**
     * Puts a window's centre at an exact place, clamped. A drag uses this with the finger's absolute
     * offset from where it started, so a move never compounds from one touch event to the next.
     */
    fun place(id: String, centerX: Float, centerY: Float): Desktop = update(id) { w ->
        w.copy(centerX = clampX(w, centerX), centerY = clampY(w, centerY))
    }

    private fun clampX(w: Window, centerX: Float): Float {
        val keep = ChromeTokens.KEEP_VISIBLE
        val minCx = w.width / 2f - (w.width - keep)
        val maxCx = Spec.REF_W - w.width / 2f + (w.width - keep)
        return centerX.coerceIn(minCx, maxCx)
    }

    private fun clampY(w: Window, centerY: Float): Float {
        val keep = ChromeTokens.KEEP_VISIBLE
        val minCy = w.height / 2f - (w.height - keep)
        // The floor of the room is the top of the taskbar strip, not the bottom of the frame: a window
        // that could be dragged over the strip would hide the way back to itself.
        val maxCy = Taskbar.strip().top - w.height / 2f
        return centerY.coerceIn(minCy, maxCy)
    }

    /** Moves a window's centre to an exact place, clamped like [moveBy]. */
    fun moveTo(id: String, centerX: Float, centerY: Float): Desktop {
        val w = byId(id) ?: return this
        return moveBy(id, centerX - w.centerX, centerY - w.centerY)
    }
}

/**
 * The pill of round glyphs that drives a window. Both chrome styles show the same pill; only its
 * side and its material differ. Keeping the glyph list here means a tap and a paint can never
 * disagree about which glyph is where.
 */
object WindowActions {
    fun glyphs(window: Window): List<PillIcon> = when (window.kind) {
        WindowKind.WEB -> listOf(PillIcon.BACK, PillIcon.RELOAD, PillIcon.EXPAND, PillIcon.CLOSE)
        WindowKind.VIDEO -> listOf(
            PillIcon.REWIND,
            if (window.playing) PillIcon.PAUSE else PillIcon.PLAY,
            PillIcon.FORWARD,
            if (window.muted) PillIcon.MUTE else PillIcon.VOLUME,
            PillIcon.EXPAND,
            PillIcon.CLOSE
        )
        WindowKind.APP -> listOf(PillIcon.EXPAND, PillIcon.CLOSE)
    }
}

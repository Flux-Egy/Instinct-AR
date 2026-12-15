package ar.instinct.core

import kotlin.math.max
import kotlin.math.min

/**
 * A window's flat rectangle and how far it is turned towards the viewer.
 *
 * A turned window covers a quad on the glass, not a rectangle, so its targets are stored in window
 * space and a tap is projected back into that space before it is tested. [Projection] owns that
 * maths; nothing here re-derives it.
 */
data class WindowSpace(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val tiltDeg: Float
) {
    fun toWindow(x: Float, y: Float): FloatArray =
        Projection.toWindow(left, top, width, height, tiltDeg, x, y)

    fun toScreen(u: Float, v: Float): FloatArray =
        Projection.toScreen(left, top, width, height, tiltDeg, u, v)
}

/**
 * Where a finger can land, in reference-frame pixels.
 *
 * The interface is drawn in a 576 x 1024 frame and was sized for gaze and hand tracking, so several
 * controls are thinner than a fingertip: an action pill is 30 px tall, which is 21 dp on a 411 dp
 * phone. Nothing painted changes here. Every control gets a hit box grown around the pixels it is
 * drawn on until it is at least 48 dp across, and the box that wins a touch is the highest-priority
 * one, then the one nearest the finger. The painted rectangle is kept beside the hit box so a press
 * can be drawn on the control itself rather than on the invisible margin around it.
 */
data class TouchTarget(
    val id: String,
    val kind: Kind,
    val hitLeft: Float,
    val hitTop: Float,
    val hitRight: Float,
    val hitBottom: Float,
    val paintLeft: Float,
    val paintTop: Float,
    val paintRight: Float,
    val paintBottom: Float,
    val priority: Int,
    /**
     * Which surface owns the point when two targets overlap. A window's z-order is its layer, so a
     * tap inside a window that is in front never lands on the window behind it.
     */
    val layer: Int = 0,
    /**
     * Set on a window target: the hit box is then in window space and the tap is projected back into
     * it first, so a turned window is hit where it is drawn rather than where its flat rectangle was.
     */
    val space: WindowSpace? = null,
    /**
     * The chrome band a window target may claim, in window space. A target's box is grown to the
     * minimum touch size and then clamped to this band, so a fingertip-sized box never reaches
     * outside the window it belongs to and never steals a tap from the window's own content.
     */
    val band: Frame2? = null
) {
    enum class Kind {
        TILE,
        TOP_GLYPH,
        ACTION_PILL,
        PAGE_ARROW,
        PALM,
        ENV_SLOT,
        ENV_DISMISS,
        PANEL_PILL_GLYPH,
        PANEL_CORNER,
        PANEL_HANDLE,
        PANEL_MEDIA_BAR,
        PANEL_BODY,
        WINDOW_GLYPH,
        WINDOW_CLOSE,
        WINDOW_DRAG,
        WINDOW_CONTENT,
        WINDOW_BODY,
        WINDOW_TAB,
        WINDOW_TAB_CLOSE,
        WINDOW_CONTROL,
        WINDOW_TRACK,
        TASKBAR_SLOT
    }

    val hitWidth: Float get() = hitRight - hitLeft
    val hitHeight: Float get() = hitBottom - hitTop
    val paintWidth: Float get() = paintRight - paintLeft
    val paintHeight: Float get() = paintBottom - paintTop
    val paintCx: Float get() = (paintLeft + paintRight) / 2f
    val paintCy: Float get() = (paintTop + paintBottom) / 2f

    /** A segment is one glyph inside a pill: its width stays the glyph's cell, only its band grows. */
    val isSegment: Boolean
        get() = kind == Kind.PANEL_PILL_GLYPH || kind == Kind.TOP_GLYPH || kind == Kind.WINDOW_GLYPH ||
            kind == Kind.WINDOW_CONTROL

    val isWindow: Boolean
        get() = kind == Kind.WINDOW_GLYPH || kind == Kind.WINDOW_CLOSE || kind == Kind.WINDOW_DRAG ||
            kind == Kind.WINDOW_CONTENT || kind == Kind.WINDOW_BODY || kind == Kind.WINDOW_TAB ||
            kind == Kind.WINDOW_TAB_CLOSE || kind == Kind.WINDOW_CONTROL || kind == Kind.WINDOW_TRACK

    fun contains(x: Float, y: Float): Boolean {
        val projected = space
        if (projected == null) {
            return x >= hitLeft && x <= hitRight && y >= hitTop && y <= hitBottom
        }
        val point = projected.toWindow(x, y)
        return point[0] >= hitLeft && point[0] <= hitRight && point[1] >= hitTop && point[1] <= hitBottom
    }

    fun distanceSquared(x: Float, y: Float): Float {
        val dx = x - paintCx
        val dy = y - paintCy
        return dx * dx + dy * dy
    }
}

/** The same rectangle moved by a delta, used to take a chrome band into window space. */
private fun Frame2.offsetBy(dx: Float, dy: Float): Frame2 =
    Frame2(left + dx, top + dy, right + dx, bottom + dy)

object Touch {

    /** The smallest box a finger hits reliably; Material's minimum touch target. */
    const val MIN_TARGET_DP = 48f

    const val PRIORITY_SEGMENT = 100
    const val PRIORITY_CLOSE = 96
    const val PRIORITY_CONTENT = 20
    const val PRIORITY_MEDIA_BAR = 95
    const val PRIORITY_CORNER = 90
    const val PRIORITY_HANDLE = 85
    const val PRIORITY_CONTROL = 70
    const val PRIORITY_ARROW = 65
    const val PRIORITY_PALM = 60
    const val PRIORITY_TILE = 50
    const val PRIORITY_BODY = 10
    const val PRIORITY_DISMISS = 1

    /**
     * How many reference pixels one dp is worth on a frame [widthDp] dp wide. The frame is 576
     * reference pixels across whatever the device is, so a 411 dp phone spends 1.4 reference pixels
     * per dp and needs a 67 px box for 48 dp, while a 576 dp frame needs only 48.
     */
    fun minTargetRef(widthDp: Float): Float =
        MIN_TARGET_DP * Spec.REF_W / max(1f, widthDp)

    /**
     * The panel a chrome target belongs to, or null for a launcher target.
     *
     * The id is `panel:<id>:<what>`, and a glyph target has one more segment than a drag target, so the
     * id ends at the first colon after the prefix. Reading back from the last colon turned
     * `window:win-browser:glyph:EXPAND` into `win-browser:glyph`, which named no window at all and made
     * a tapped glyph do nothing.
     */
    fun panelIdOf(id: String): String? =
        if (id.startsWith("panel:")) id.removePrefix("panel:").substringBefore(':') else null

    /** The window a window target belongs to, or null for a launcher or panel target. */
    fun windowIdOf(id: String): String? = when {
        id.startsWith("window:") -> id.removePrefix("window:").substringBefore(':')
        // A taskbar slot stands for a window too, and its id is the window id and nothing else. Reading
        // only the window prefix made a tapped slot log as a hit and then do nothing at all.
        id.startsWith("taskbar:") -> id.removePrefix("taskbar:")
        else -> null
    }

    /** The tab a tab target stands for, or [WindowStrips.NEW_TAB_INDEX] for the new-tab control. */
    fun tabIndexOf(id: String): Int? =
        if (id.startsWith("window:")) id.substringAfterLast(':').toIntOrNull() else null

    /** The glyph a pill target stands for, on a window's pill or on a panel's. */
    fun pillIconOf(id: String): PillIcon? {
        if (!id.startsWith("panel:") && !id.startsWith("window:")) return null
        val name = id.substringAfterLast(':')
        return PillIcon.values().firstOrNull { it.name == name }
    }

    /**
     * Every target in the scene, in the order a finger should find them.
     *
     * [taskbar] is the strip a taskbar occupies, when one exists: it is where a minimised window is
     * brought back. Nothing draws a taskbar yet, so the app passes null and the slots do not exist.
     */
    /**
     * How far a window stands turned towards the viewer, in degrees.
     *
     * feat/room owns the turn and its branch gives a window the field for it; until that lands every
     * window stands flat, and a flat window is the plain rectangle in [Projection]. When the field
     * arrives this is the one line that changes, and every window target follows it.
     */
    private fun defaultTilt(window: Window): Float = window.tiltDeg

    fun targets(
        scene: Scene,
        minRef: Float,
        taskbar: Frame2? = null,
        tiltOf: (Window) -> Float = ::defaultTilt
    ): List<TouchTarget> {
        val out = ArrayList<TouchTarget>(40)
        if (scene.envMenu) {
            // The menu owns the frame while it is open: a slot picks, anything else closes it.
            out.add(
                box(
                    "env:dismiss", TouchTarget.Kind.ENV_DISMISS,
                    Spec.REF_W / 2f, Spec.REF_H / 2f, Spec.REF_W / 2f, Spec.REF_H / 2f,
                    minRef, PRIORITY_DISMISS, segment = true
                )
            )
            Environments.options.forEachIndexed { index, option ->
                val row = index / 5
                val col = index % 5
                val cx = Spec.ENV_LEFT + Spec.ENV_THUMB / 2f + col * Spec.ENV_PITCH
                val cy = if (row == 0) Spec.ENV_ROW1_Y else Spec.ENV_ROW2_Y
                out.add(
                    box(
                        "env:${option.id}", TouchTarget.Kind.ENV_SLOT, cx, cy,
                        Spec.ENV_THUMB / 2f, Spec.ENV_THUMB / 2f, minRef, PRIORITY_SEGMENT,
                        hitHalfW = Spec.ENV_PITCH / 2f, hitHalfH = 50f
                    )
                )
            }
            return out
        }
        val launcher = scene.launcher
        val launcherOpen = (launcher?.alpha ?: 0f) > 0.5f
        // Whatever is not drawn must not be touchable: the painter draws either the windows or the
        // older panels, never both, and nothing under an open launcher.
        if (!launcherOpen) {
            if (scene.desktop != null) {
                addWindows(scene, minRef, out, taskbar, tiltOf)
            } else {
                addPanels(scene, minRef, out)
            }
        }
        if (launcher != null) {
            if (launcherOpen) addLauncher(launcher, minRef, out)
            // The palm button stays lit and tappable while the launcher is closed: it is the only way back.
            launcher.palm?.let { palm ->
                out.add(
                    box(
                        "palm", TouchTarget.Kind.PALM, palm.cx, palm.cy,
                        Spec.PALM_BUTTON / 2f, Spec.PALM_BUTTON / 2f, minRef, PRIORITY_PALM
                    )
                )
            }
        }
        return out
    }

    fun hit(
        scene: Scene,
        x: Float,
        y: Float,
        minRef: Float,
        taskbar: Frame2? = null,
        tiltOf: (Window) -> Float = ::defaultTilt
    ): TouchTarget? {
        var best: TouchTarget? = null
        var bestDistance = Float.MAX_VALUE
        for (target in targets(scene, minRef, taskbar, tiltOf)) {
            if (!target.contains(x, y)) continue
            val current = best
            val distance = target.distanceSquared(x, y)
            val wins = current == null ||
                target.layer > current.layer ||
                (target.layer == current.layer && target.priority > current.priority) ||
                (target.layer == current.layer && target.priority == current.priority && distance < bestDistance)
            if (wins) {
                best = target
                bestDistance = distance
            }
        }
        return best
    }

    private fun addLauncher(state: LauncherState, minRef: Float, out: MutableList<TouchTarget>) {
        val gx = Spec.REF_W / 2f
        // The middle glyph opens the environment menu and the right one the list of the user's apps.
        // The left glyph is drawn only (docs/LIMITS.md), so it has no target: an honest dead mark
        // rather than an invisible box that would steal the tap meant for its neighbour.
        out.add(
            box(
                "top:env", TouchTarget.Kind.TOP_GLYPH, gx, Spec.TOP_PILL_Y,
                17f, Spec.TOP_PILL_H / 2f, minRef, PRIORITY_CONTROL, segment = true
            )
        )
        out.add(
            box(
                "top:apps", TouchTarget.Kind.TOP_GLYPH, gx + 34f, Spec.TOP_PILL_Y,
                17f, Spec.TOP_PILL_H / 2f, minRef, PRIORITY_CONTROL, segment = true
            )
        )

        val gap = 12f
        val totalW = Spec.ACTION_PILL_W * 3f + gap * 2f
        val startX = Spec.REF_W / 2f - totalW / 2f
        val pills = listOf("pill:exit", "pill:arrange", "pill:open")
        pills.forEachIndexed { index, id ->
            val left = startX + (Spec.ACTION_PILL_W + gap) * index
            out.add(
                box(
                    id, TouchTarget.Kind.ACTION_PILL,
                    left + Spec.ACTION_PILL_W / 2f, Spec.ACTION_PILL_Y,
                    Spec.ACTION_PILL_W / 2f, Spec.ACTION_PILL_H / 2f,
                    minRef, PRIORITY_CONTROL
                )
            )
        }
        out.add(
            box(
                "arrow:next", TouchTarget.Kind.PAGE_ARROW,
                Spec.REF_W / 2f + totalW / 2f + 22f, Spec.ACTION_PILL_Y,
                14f, 14f, minRef, PRIORITY_ARROW
            )
        )

        val page = state.tiles?.let { LauncherPage(it) }
            ?: LauncherCatalog.pages[state.pageIndex.coerceIn(0, LauncherCatalog.pages.size - 1)]
        val slots = Gestures.launcherSlots(page.tiles.size)
        page.tiles.indices.forEach { index ->
            val (x, y) = slots[index]
            out.add(
                box(
                    "tile:$index", TouchTarget.Kind.TILE, x, y,
                    Spec.ICON_D / 2f, Spec.ICON_D / 2f, minRef, PRIORITY_TILE,
                    hitHalfW = Spec.ICON_PITCH_X / 2f, hitHalfH = Spec.ICON_PITCH_Y / 2f
                )
            )
        }
    }

    private fun addPanels(scene: Scene, minRef: Float, out: MutableList<TouchTarget>) {
        for (panel in scene.panels) {
            val icons = panel.pillIcons()
            val pillCy = panel.pillCenterY()
            val pillLeft = panel.centerX - Spec.CONTROL_PILL_W / 2f
            val pitch = (Spec.CONTROL_PILL_W - 28f) / (icons.size - 1).coerceAtLeast(1)
            icons.forEachIndexed { index, icon ->
                out.add(
                    box(
                        "panel:${panel.id}:${icon.name}", TouchTarget.Kind.PANEL_PILL_GLYPH,
                        pillLeft + 14f + pitch * index, pillCy,
                        pitch / 2f, Spec.CONTROL_PILL_H / 2f,
                        minRef, PRIORITY_SEGMENT, segment = true
                    )
                )
            }
            out.add(
                box(
                    "panel:${panel.id}:corner", TouchTarget.Kind.PANEL_CORNER,
                    panel.right, panel.bottom,
                    Spec.BRACKET_ARM / 2f + 8f, Spec.BRACKET_ARM / 2f + 8f,
                    minRef, PRIORITY_CORNER
                )
            )
            // A video panel draws a scrubber 12 px under its bottom edge, so its grip sits in the
            // band above that edge and the scrubber takes the band below it. Two controls cannot
            // both own the same 48 dp, and the split keeps each one centred on what it moves.
            val gripCy = if (panel.kind == PanelKind.WEB) panel.bottom else panel.bottom - minRef / 2f
            out.add(
                box(
                    "panel:${panel.id}:handle", TouchTarget.Kind.PANEL_HANDLE,
                    panel.centerX, panel.bottom - Spec.HANDLE_H / 2f,
                    Spec.HANDLE_W / 2f, Spec.HANDLE_H / 2f,
                    minRef, PRIORITY_HANDLE,
                    hitCy = gripCy, hitHalfW = Spec.HANDLE_W / 2f + 12f
                )
            )
            if (panel.kind != PanelKind.WEB) {
                out.add(
                    box(
                        "panel:${panel.id}:bar", TouchTarget.Kind.PANEL_MEDIA_BAR,
                        panel.centerX, panel.bottom + Spec.MEDIA_BAR_H + 6f,
                        Spec.MEDIA_BAR_W / 2f, Spec.MEDIA_BAR_H / 2f + 10f,
                        minRef, PRIORITY_MEDIA_BAR,
                        hitCy = panel.bottom + minRef / 2f,
                        hitHalfW = Spec.MEDIA_BAR_W / 2f + 10f
                    )
                )
            }
            out.add(
                box(
                    "panel:${panel.id}:body", TouchTarget.Kind.PANEL_BODY,
                    panel.centerX, panel.centerY, panel.width / 2f, panel.height / 2f,
                    minRef, PRIORITY_BODY
                )
            )
        }
    }

    /**
     * The windows on the desktop, back to front. Every rectangle comes from the chrome style that
     * draws the window, so a tap and a paint cannot disagree: the drag strip is the title bar in one
     * style and the handle band inside the bottom edge in the other, and this code never cares which.
     */
    private fun addWindows(
        scene: Scene,
        minRef: Float,
        out: MutableList<TouchTarget>,
        taskbar: Frame2?,
        tiltOf: (Window) -> Float
    ) {
        val desktop = scene.desktop ?: return
        val chrome = scene.chrome
        for (window in desktop.visible()) {
            val layer = window.z
            val space = WindowSpace(window.left, window.top, window.width, window.height, tiltOf(window))
            fun add(
                id: String,
                kind: TouchTarget.Kind,
                rect: Frame2,
                band: Frame2,
                priority: Int,
                segment: Boolean = false
            ) {
                // Every rectangle is taken from the chrome style and moved into window space, so the
                // one projection covers the whole window and no target re-derives a pitch or a slot.
                val u = rect.centerX - window.left
                val v = rect.centerY - window.top
                val centre = space.toScreen(u, v)
                out.add(
                    TouchTarget(
                        id = id,
                        kind = kind,
                        hitLeft = u - rect.width / 2f,
                        hitTop = v - rect.height / 2f,
                        hitRight = u + rect.width / 2f,
                        hitBottom = v + rect.height / 2f,
                        paintLeft = centre[0] - rect.width / 2f,
                        paintTop = centre[1] - rect.height / 2f,
                        paintRight = centre[0] + rect.width / 2f,
                        paintBottom = centre[1] + rect.height / 2f,
                        priority = priority,
                        layer = layer,
                        space = space,
                        band = band.offsetBy(-window.left, -window.top)
                    ).paddedTo(minRef, segment).fitInside(band.offsetBy(-window.left, -window.top), minRef, segment)
                )
            }
            // A band is the room a control legitimately owns: its painted rect, grown to a fingertip's
            // height on the side away from the window's content and never into the content itself. It
            // always contains the painted rect, and it stops at [limit], the window edge it must not
            // cross, so a fingertip box can never reach over the page the window hosts.
            fun band(rect: Frame2, up: Boolean, limit: Float): Frame2 {
                val deficit = max(0f, minRef - rect.height)
                return if (up) {
                    Frame2(
                        rect.left,
                        rect.top - deficit,
                        rect.right,
                        max(rect.bottom, min(rect.bottom + deficit, limit))
                    )
                } else {
                    Frame2(
                        rect.left,
                        min(rect.top, max(rect.top - deficit, limit)),
                        rect.right,
                        rect.bottom + deficit
                    )
                }
            }
            val pill = chrome.pillRect(window)
            val pillAbove = pill.centerY < window.centerY
            val pillBand = band(pill, up = pillAbove, limit = if (pillAbove) window.top else window.bottom)
            chrome.pillGlyphs(window).forEachIndexed { index, icon ->
                val (gx, gy) = chrome.pillGlyphCenter(window, index)
                val halfW = ChromeTokens.PILL_PITCH / 2f
                add(
                    "window:${window.id}:glyph:${icon.name}", TouchTarget.Kind.WINDOW_GLYPH,
                    Frame2(gx - halfW, gy - ChromeTokens.PILL_H / 2f, gx + halfW, gy + ChromeTokens.PILL_H / 2f),
                    pillBand, PRIORITY_SEGMENT, segment = true
                )
            }
            // The close button is drawn 24 units across, under the floor: the box grows around it, the
            // drawing stays the size the reference shows, and the box stays inside the band it sits in,
            // so it can never reach outside the window or over the page under it.
            val drag = chrome.dragRect(window)
            val titleBar = chrome.titleBarHeight > 0f
            // A title bar grows upward, out of the top of the window; a handle band inside the bottom
            // edge grows downward, into the empty strip under it.
            val dragBand = if (titleBar) {
                band(drag, up = true, limit = Float.NEGATIVE_INFINITY)
            } else {
                band(drag, up = false, limit = window.bottom)
            }
            add(
                "window:${window.id}:close", TouchTarget.Kind.WINDOW_CLOSE, chrome.closeRect(window),
                if (titleBar) dragBand else pillBand, PRIORITY_CLOSE
            )
            add("window:${window.id}:drag", TouchTarget.Kind.WINDOW_DRAG, drag, dragBand, PRIORITY_HANDLE)
            add("window:${window.id}:content", TouchTarget.Kind.WINDOW_CONTENT, chrome.contentRect(window), chrome.contentRect(window), PRIORITY_CONTENT)
            add("window:${window.id}:body", TouchTarget.Kind.WINDOW_BODY, window.frame, window.frame, PRIORITY_BODY)
            // The tab strip and the control bar are the window's own furniture. Each target takes its
            // rectangle from the same strips the painter draws, and its band is the slot the chrome
            // carves out of the window, so a tab can never be read as the title bar and a control
            // never as the page under it.
            chrome.topSlotRect(window)?.let { slot ->
                WindowStrips.tabs(window, slot).forEach { tab ->
                    add(
                        "window:${window.id}:tab:${tab.index}", TouchTarget.Kind.WINDOW_TAB,
                        tab.frame, slot, PRIORITY_CONTROL
                    )
                }
                WindowStrips.newTabFrame(window, slot)?.let { plus ->
                    add(
                        "window:${window.id}:tab:${WindowStrips.NEW_TAB_INDEX}", TouchTarget.Kind.WINDOW_TAB,
                        plus, slot, PRIORITY_CONTROL
                    )
                }
                WindowStrips.tabCloseFrame(window, slot)?.let { cross ->
                    add(
                        "window:${window.id}:tabclose", TouchTarget.Kind.WINDOW_TAB_CLOSE,
                        cross, slot, PRIORITY_CLOSE
                    )
                }
            }
            chrome.bottomSlotRect(window)?.let { bar ->
                WindowStrips.controlGlyphs(window).forEachIndexed { index, icon ->
                    val (gx, gy) = WindowStrips.controlGlyphCenter(bar, index)
                    val halfW = ChromeTokens.PILL_PITCH / 2f
                    add(
                        "window:${window.id}:control:${icon.name}", TouchTarget.Kind.WINDOW_CONTROL,
                        Frame2(gx - halfW, gy - ChromeTokens.PILL_H / 2f, gx + halfW, gy + ChromeTokens.PILL_H / 2f),
                        bar, PRIORITY_SEGMENT, segment = true
                    )
                }
                if (WindowStrips.controlGlyphs(window).isNotEmpty()) {
                    add(
                        "window:${window.id}:track", TouchTarget.Kind.WINDOW_TRACK,
                        WindowStrips.trackFrame(window, bar), bar, PRIORITY_BODY
                    )
                }
            }
        }
        if (taskbar != null && desktop.windows.isNotEmpty()) {
            // The taskbar is drawn over the desktop, so its slots sit above every window rather than
            // on the first window's layer, where a window would swallow their taps.
            val topLayer = (desktop.windows.maxOfOrNull { it.z } ?: 0) + 1
            // One slot per open window, laid out by [Taskbar] so the box a finger lands on is the box
            // that was drawn. The hit box is the whole pitch, so two neighbouring slots leave no dead
            // gap between them for a tap to fall through.
            for (slot in Taskbar.slots(desktop)) {
                out.add(
                    box(
                        "taskbar:${slot.windowId}", TouchTarget.Kind.TASKBAR_SLOT,
                        slot.rect.centerX, slot.rect.centerY, slot.rect.width / 2f, slot.rect.height / 2f,
                        minRef, PRIORITY_CONTROL, layer = topLayer,
                        hitHalfW = slot.pitch / 2f, hitHalfH = ChromeTokens.TASKBAR_H / 2f
                    )
                )
            }
        }
    }

    /**
     * Fits a window target's box inside the band it belongs to.
     *
     * Growing a box to a fingertip's size must never push it outside the window, and never over the
     * content the window hosts. So the box is first stopped at its band, and where that stop shrank it
     * below the minimum size the box slides back inside the band instead of shrinking: an
     * edge-anchored control keeps a fingertip-sized box, anchored inside the window, rather than a box
     * that leaks out of it.
     */
    private fun TouchTarget.fitInside(band: Frame2, minRef: Float, segment: Boolean): TouchTarget {
        var left = max(hitLeft, band.left)
        var right = min(hitRight, band.right)
        var top = max(hitTop, band.top)
        var bottom = min(hitBottom, band.bottom)
        val wantedWidth = min(if (segment) hitRight - hitLeft else minRef, band.width)
        val wantedHeight = min(minRef, band.height)
        if (right - left < wantedWidth) {
            left = left.coerceIn(band.left, band.right - wantedWidth)
            right = left + wantedWidth
        }
        if (bottom - top < wantedHeight) {
            top = top.coerceIn(band.top, band.bottom - wantedHeight)
            bottom = top + wantedHeight
        }
        return copy(hitLeft = left, hitTop = top, hitRight = right, hitBottom = bottom)
    }

    /**
     * Grows a window target's box in window space until it is the minimum touch size. A segment of a
     * pill keeps its own width and only its band grows, so its neighbour keeps its half.
     */
    private fun TouchTarget.paddedTo(minRef: Float, segment: Boolean): TouchTarget {
        val half = minRef / 2f
        val cx = (hitLeft + hitRight) / 2f
        val cy = (hitTop + hitBottom) / 2f
        val halfW = if (segment) (hitRight - hitLeft) / 2f else max((hitRight - hitLeft) / 2f, half)
        val halfH = max((hitBottom - hitTop) / 2f, half)
        return copy(
            hitLeft = cx - halfW,
            hitTop = cy - halfH,
            hitRight = cx + halfW,
            hitBottom = cy + halfH
        )
    }

    /**
     * One target. The hit box is the painted box grown to the minimum touch size unless the control
     * is a segment of a pill, in which case only its band grows so its neighbour keeps its half.
     */
    private fun box(
        id: String,
        kind: TouchTarget.Kind,
        cx: Float,
        cy: Float,
        paintHalfW: Float,
        paintHalfH: Float,
        minRef: Float,
        priority: Int,
        segment: Boolean = false,
        hitCx: Float = cx,
        hitCy: Float = cy,
        hitHalfW: Float = paintHalfW,
        hitHalfH: Float = paintHalfH,
        layer: Int = 0
    ): TouchTarget {
        val halfW = if (segment) hitHalfW else max(hitHalfW, minRef / 2f)
        val halfH = max(hitHalfH, minRef / 2f)
        return TouchTarget(
            id = id,
            kind = kind,
            hitLeft = hitCx - halfW,
            hitTop = hitCy - halfH,
            hitRight = hitCx + halfW,
            hitBottom = hitCy + halfH,
            paintLeft = cx - paintHalfW,
            paintTop = cy - paintHalfH,
            paintRight = cx + paintHalfW,
            paintBottom = cy + paintHalfH,
            priority = priority,
            layer = layer
        )
    }
}

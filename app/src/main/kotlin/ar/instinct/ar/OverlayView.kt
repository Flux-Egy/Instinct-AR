package ar.instinct.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt
import ar.instinct.core.Environments
import ar.instinct.core.Gestures
import ar.instinct.core.LauncherCatalog
import ar.instinct.core.LauncherState
import ar.instinct.core.LauncherTile
import ar.instinct.core.Panel
import ar.instinct.core.PanelKind
import ar.instinct.core.PillIcon
import ar.instinct.core.Scene
import ar.instinct.core.ScenePainter
import ar.instinct.core.Spec
import ar.instinct.core.Window
import ar.instinct.core.WindowPainter
import ar.instinct.core.WindowStrips
import ar.instinct.core.WindowPart
import ar.instinct.core.withYawDegrees

/**
 * Draws the whole interface with the shared ScenePainter. In live mode the camera image sits behind
 * this view; in screenshot mode a neutral stand-in background is drawn here so captures are stable.
 */
class OverlayView(context: Context) : View(context) {

    private val painter = ScenePainter(glassEnabled = DeviceProfile.glassEnabled(context))
    private val tag = "InstinctTouch"
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    var apps: AppRepository? = null
    var backdrop: BackdropBlur? = null

    /** The user's own apps, added from the picker; empty means the built-in catalogue. */
    var userTiles: List<LauncherTile> = emptyList()
        set(value) {
            field = value
            rebuildLauncher()
            invalidate()
        }

    var onArrangeRequested: (() -> Unit)? = null

    /** Fired when a catalogue tile is tapped; the activity decides what it opens. */
    var onTileSelected: ((LauncherTile) -> Unit)? = null

    /** Fired by the third action pill, which opens a real page in a panel. */
    var onOpenPanel: (() -> Unit)? = null

    /** Fired when the environment menu selects a slot. */
    var onEnvironmentSelected: ((String) -> Unit)? = null

    /** Fired while the media bar of a video panel is dragged, with the fraction of the clip. */
    var onPanelScrub: ((Panel, Float) -> Unit)? = null

    /** Fired by the خروج pill, which leaves the interface. */
    var onExitRequested: (() -> Unit)? = null

    /** Fired when a glyph on the focused panel's control pill is tapped. */
    var onPanelAction: ((Panel, PillIcon) -> Unit)? = null

    /** Fired when a glyph on a window's floating pill is tapped. */
    var onWindowAction: ((Window, PillIcon) -> Unit)? = null
    /** Fired by a tap on a tab, with the tab's index or [WindowStrips.NEW_TAB_INDEX]. */
    var onWindowTab: ((Window, Int) -> Unit)? = null
    /** Fired by a tap on the close cross of the selected tab. */
    var onWindowTabClose: ((Window, Int) -> Unit)? = null
    /** Fired by a tap on the control bar's track, with the fraction of the clip it asks for. */
    var onWindowTrack: ((Window, Float) -> Unit)? = null

    /** Fired by a window's close control, wherever the current chrome style draws it. */
    var onWindowClose: ((Window) -> Unit)? = null

    /** Fired after a panel has been moved or resized, so the arrangement can be saved. */
    var onPanelGeometryChanged: (() -> Unit)? = null

    private enum class Drag { NONE, MOVE, RESIZE, SCRUB, WINDOW }
    private var drag = Drag.NONE
    private var dragPanelId: String? = null
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragStartCenterX = 0f
    private var dragStartCenterY = 0f
    private var dragStartLeft = 0f
    private var dragStartTop = 0f
    private var dragStartWidth = 0f
    private var dragStartHeight = 0f

    /** The scene as it was last drawn, including the yaw shift applied to panels. */
    var drawnScene: Scene = Scene()
        private set

    var scene: Scene = Scene()
        set(value) {
            field = value
            if (!rebuilding) {
                rebuilding = true
                try {
                    rebuildLauncher()
                } finally {
                    rebuilding = false
                }
            }
            invalidate()
        }

    /** Environment slot from assets/envs, or null for the live camera room. */
    var environment: String? = null
        set(value) {
            field = value
            invalidate()
        }

    var drawStandInBackground: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var yawDeg = 0f
    private var rebuilding = false
    private var effective: Scene = Scene()

    /**
     * Merges the user's own apps into the launcher tiles. The guard in the [scene] setter keeps this
     * assignment from re-entering the setter: without it, assigning `scene` here called the setter,
     * which called this again, until the stack ran out and the app died on launch.
     */
    private fun rebuildLauncher() {
        val base = scene.launcher ?: return
        if (userTiles.isEmpty()) {
            // Nothing from the device yet: keep the built-in catalogue so a preview still renders.
            val next = scene.copy(launcher = base.copy(tiles = null))
            if (next != scene) scene = next
            return
        }
        val pages = userTiles.chunked(TILES_PER_PAGE)
        val index = base.pageIndex.coerceIn(0, pages.size - 1)
        val next = scene.copy(launcher = base.copy(pageIndex = index, tiles = pages[index]))
        if (next != scene) scene = next
    }

    /**
     * Starts a drag. A window's drag strip is whatever the chrome style says it is: the title bar in
     * the light style, the handle bar inside the bottom edge in the dark one. Panels keep their own
     * handle and corner for the older launcher flow.
     */
    private fun beginDrag(x: Float, y: Float) {
        val desktop = effective.desktop
        if (desktop != null) {
            val hit = WindowPainter.resolve(desktop, effective.chrome, x, y)
            // The drag start comes from the scene, not from `effective`: effective has the yaw shift
            // applied, and the drag writes to the scene, so taking the shifted centre made every
            // press move the window by the yaw offset and look like a drag.
            val target = hit?.let { scene.desktop?.byId(it.window.id) }
            if (hit != null && hit.part == WindowPart.DRAG && target != null) {
                drag = Drag.WINDOW
                dragPanelId = target.id
                dragStartX = x
                dragStartY = y
                dragStartCenterX = target.centerX
                dragStartCenterY = target.centerY
                Log.i(tag, "window drag start ${target.id} at ${x.toInt()},${y.toInt()}")
            }
            return
        }
        val focused = effective.panels.lastOrNull { it.focused } ?: effective.panels.lastOrNull() ?: return
        val handleY = focused.bottom - Spec.HANDLE_H
        val onHandle = kotlin.math.abs(y - handleY) <= 14f &&
            kotlin.math.abs(x - focused.centerX) <= Spec.HANDLE_W / 2f + 12f
        val onBracket = kotlin.math.abs(x - focused.right) <= Spec.BRACKET_ARM + 10f &&
            kotlin.math.abs(y - focused.bottom) <= Spec.BRACKET_ARM + 10f
        val barY = focused.bottom + Spec.MEDIA_BAR_H + 6f
        val onBar = focused.kind == PanelKind.VIDEO &&
            kotlin.math.abs(y - barY) <= 18f &&
            kotlin.math.abs(x - focused.centerX) <= Spec.MEDIA_BAR_W / 2f + 10f
        drag = when {
            onBar -> Drag.SCRUB
            onBracket -> Drag.RESIZE
            onHandle -> Drag.MOVE
            else -> Drag.NONE
        }
        if (drag == Drag.NONE) return
        dragPanelId = focused.id
        dragStartX = x
        dragStartY = y
        dragStartCenterX = focused.centerX
        dragStartCenterY = focused.centerY
        dragStartLeft = focused.left
        dragStartTop = focused.top
        dragStartWidth = focused.width
        dragStartHeight = focused.height
    }

    /** Applies the drag to the panel or the window. Returns true when something actually changed. */
    private fun updateDrag(x: Float, y: Float): Boolean {
        if (drag == Drag.NONE) return false
        if (drag == Drag.WINDOW) {
            val id = dragPanelId ?: return false
            val desktop = scene.desktop ?: return false
            val current = desktop.byId(id) ?: return false
            // place() always builds a new Desktop, so "did it move" has to be read off the window's
            // position. Comparing the Desktop objects made a tap on the drag strip look like a drag.
            val moved = desktop.place(id, dragStartCenterX + (x - dragStartX), dragStartCenterY + (y - dragStartY))
            val after = moved.byId(id) ?: return false
            if (after.centerX == current.centerX && after.centerY == current.centerY) return false
            scene = scene.copy(desktop = moved)
            return true
        }
        val id = dragPanelId ?: return false
        val dx = x - dragStartX
        val dy = y - dragStartY
        var changed = false
        val panels = scene.panels.map { panel ->
            if (panel.id != id) return@map panel
            changed = true
            when (drag) {
                Drag.MOVE -> {
                    val margin = 12f
                    val cx = (dragStartCenterX + dx)
                        .coerceIn(panel.width / 2f - margin + 0f, Spec.REF_W - panel.width / 2f + margin)
                    val cy = (dragStartCenterY + dy)
                        .coerceIn(panel.height / 2f, Spec.REF_H - panel.height / 2f)
                    panel.copy(centerX = cx, centerY = cy)
                }
                Drag.RESIZE -> {
                    // The corner under the finger moves and the opposite corner stays put, which is
                    // what a corner handle means. Growing around the centre moved both edges at once.
                    val maxW = (Spec.REF_W - dragStartLeft - 6f).coerceAtLeast(Spec.MIN_PANEL_W)
                    val maxH = (Spec.REF_H - dragStartTop - 6f).coerceAtLeast(Spec.MIN_PANEL_H)
                    val w = (dragStartWidth + dx).coerceIn(Spec.MIN_PANEL_W, maxW)
                    val h = (dragStartHeight + dy).coerceIn(Spec.MIN_PANEL_H, maxH)
                    panel.copy(
                        width = w,
                        height = h,
                        centerX = dragStartLeft + w / 2f,
                        centerY = dragStartTop + h / 2f
                    )
                }
                Drag.NONE, Drag.SCRUB, Drag.WINDOW -> panel
            }
        }
        if (drag == Drag.SCRUB) {
            val panel = panels.firstOrNull { it.id == id } ?: return false
            val left = panel.centerX - Spec.MEDIA_BAR_W / 2f
            val fraction = ((x - left) / Spec.MEDIA_BAR_W).coerceIn(0f, 1f)
            onPanelScrub?.invoke(panel, fraction)
        }
        if (changed) scene = scene.copy(panels = panels)
        return changed
    }

    /** Swipe left and right to change launcher page. */
    /** The arrow always moves on, so the last page returns to the first instead of going dead. */
    private fun advancePage() {
        val base = scene.launcher ?: return
        val pages = maxOf(1, (userTiles.size + TILES_PER_PAGE - 1) / TILES_PER_PAGE)
        if (pages <= 1) return
        val next = if (base.pageIndex + 1 >= pages) 0 else base.pageIndex + 1
        rebuilding = true
        try {
            scene = scene.copy(launcher = base.copy(pageIndex = next))
        } finally {
            rebuilding = false
        }
        rebuildLauncher()
    }

    private fun changePage(direction: Int) {
        val base = scene.launcher ?: return
        val pages = maxOf(1, (userTiles.size + TILES_PER_PAGE - 1) / TILES_PER_PAGE)
        val next = (base.pageIndex + direction).coerceIn(0, pages - 1)
        if (next == base.pageIndex) return
        rebuilding = true
        try {
            scene = scene.copy(launcher = base.copy(pageIndex = next))
        } finally {
            rebuilding = false
        }
        rebuildLauncher()
    }

    fun setYaw(degrees: Float) {
        if (kotlin.math.abs(degrees - yawDeg) < 0.1f) return
        yawDeg = degrees
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        backgroundPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF2A2A2E.toInt(), 0xFF141416.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
    }

    /** The focused window's or panel's rectangle in reference units, for the touch log. */
    private fun rectOf(): String {
        val window = effective.desktop?.focused()
        if (window != null) {
            return "window ${window.id} ${window.left.toInt()},${window.top.toInt()}," +
                "${window.right.toInt()},${window.bottom.toInt()}"
        }
        val p = effective.panels.lastOrNull { it.focused } ?: effective.panels.lastOrNull()
            ?: return "none"
        return "${p.left.toInt()},${p.top.toInt()},${p.right.toInt()},${p.bottom.toInt()}"
    }

    override fun onDraw(canvas: Canvas) {
        if (drawStandInBackground && environment == null) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        }
        effective = if (environment == null) {
            scene.withYawDegrees(yawDeg)
        } else {
            scene.withYawDegrees(0f).copy(environment = environment, yawDeg = yawDeg)
        }
        drawnScene = effective
        painter.paint(
            AndroidCanvas(canvas, context.assets, apps, backdrop),
            effective,
            width.toFloat(),
            height.toFloat()
        )
    }

    private var downX = 0f
    private var downY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val scale0 = width.toFloat() / Spec.REF_W
        if (event.action == MotionEvent.ACTION_DOWN) {
            downX = event.x / scale0
            downY = event.y / scale0
            beginDrag(downX, downY)
            Log.i(tag, "DOWN ${downX.toInt()},${downY.toInt()} drag=$drag rect=${rectOf()}")
            return true
        }
        if (event.action == MotionEvent.ACTION_MOVE) {
            val changed = updateDrag(event.x / scale0, event.y / scale0)
            Log.i(tag, "MOVE ${(event.x / scale0).toInt()},${(event.y / scale0).toInt()} changed=$changed rect=${rectOf()}")
            return true
        }
        if (event.action == MotionEvent.ACTION_CANCEL) {
            Log.i(tag, "CANCEL drag=$drag rect=${rectOf()}")
            drag = Drag.NONE
            return true
        }
        if (event.action != MotionEvent.ACTION_UP) return true
        val scale = width.toFloat() / Spec.REF_W
        val x = event.x / scale
        val y = event.y / scale
        // Environment menu: tap a thumbnail to pick a slot.
        if (effective.envMenu) {
            Environments.options.forEachIndexed { index, option ->
                val row = index / 5
                val col = index % 5
                val cx = Spec.ENV_LEFT + Spec.ENV_THUMB / 2f + col * Spec.ENV_PITCH
                val cy = if (row == 0) Spec.ENV_ROW1_Y else Spec.ENV_ROW2_Y
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy <= (Spec.ENV_THUMB / 2f + 8f) * (Spec.ENV_THUMB / 2f + 8f)) {
                    onEnvironmentSelected?.invoke(option.id)
                    return true
                }
            }
            // A tap anywhere else closes the menu. Without this the menu was a dead end: the only
            // way out was to pick an environment.
            Log.i(tag, "env menu dismissed")
            scene = scene.copy(envMenu = false)
            return true
        }

        Log.i(tag, "UP ${x.toInt()},${y.toInt()} drag=$drag rect=${rectOf()}")
        // A window drag ends here, so it is never read as a tap on the window underneath it.
        if (drag == Drag.WINDOW) {
            val moved = updateDrag(x, y)
            val id = dragPanelId
            drag = Drag.NONE
            Log.i(tag, "window drag settled moved=$moved rect=${rectOf()}")
            // A press on the drag strip that never moved is a tap on the window: bring it forward,
            // otherwise a window behind another could only be reached by dragging it.
            if (!moved && id != null) {
                val desktop = scene.desktop
                if (desktop != null && !desktop.isFocused(id)) {
                    Log.i(tag, "window raise $id")
                    scene = scene.copy(desktop = desktop.raise(id))
                }
            }
            return true
        }
        // Windows: the pill drives the focused window, the close control closes it, and a tap
        // anywhere on a window brings it forward.
        val desktop = effective.desktop
        if (desktop != null) {
            val hit = WindowPainter.resolve(desktop, effective.chrome, x, y)
            if (hit != null) {
                when (hit.part) {
                    WindowPart.PILL_GLYPH -> {
                        val glyph = hit.glyph
                        Log.i(tag, "window pill $glyph on ${hit.window.id}")
                        if (glyph != null) onWindowAction?.invoke(hit.window, glyph)
                    }
                    WindowPart.CLOSE -> {
                        Log.i(tag, "window close ${hit.window.id}")
                        onWindowClose?.invoke(hit.window)
                    }
                    WindowPart.TAB -> {
                        val index = hit.tabIndex
                        Log.i(tag, "window tab $index on ${hit.window.id}")
                        if (index != null) onWindowTab?.invoke(hit.window, index)
                    }
                    WindowPart.TAB_CLOSE -> {
                        Log.i(tag, "window tab close ${hit.window.selectedTab} on ${hit.window.id}")
                        onWindowTabClose?.invoke(hit.window, hit.window.selectedTab)
                    }
                    WindowPart.CONTROL -> {
                        val glyph = hit.glyph
                        Log.i(tag, "window control $glyph on ${hit.window.id}")
                        if (glyph != null) onWindowAction?.invoke(hit.window, glyph)
                    }
                    WindowPart.TRACK -> {
                        val fraction = hit.fraction
                        Log.i(tag, "window track $fraction on ${hit.window.id}")
                        if (fraction != null) onWindowTrack?.invoke(hit.window, fraction)
                    }
                    WindowPart.DRAG, WindowPart.BODY -> {
                        if (!desktop.isFocused(hit.window.id)) {
                            Log.i(tag, "window raise ${hit.window.id}")
                            scene = scene.copy(desktop = desktop.raise(hit.window.id))
                        }
                    }
                }
            }
            return true
        }
        // A drag has to finish here even when no launcher is open: a panel is exactly the case where
        // the launcher has already handed the frame over, and the old order skipped saving geometry.
        if (drag != Drag.NONE) {
            val moved = updateDrag(x, y)
            drag = Drag.NONE
            if (moved) {
                Log.i(tag, "geometry settled rect=${rectOf()}")
                onPanelGeometryChanged?.invoke()
                return true
            }
        }

        // The control pill: five or seven glyphs on a capsule attached to the focused panel. The
        // pitch matches the painter so a tap lands on the glyph the user sees under his finger.
        val pillPanel = effective.panels.lastOrNull { it.focused } ?: effective.panels.lastOrNull()
        if (pillPanel != null) {
            val icons = pillPanel.pillIcons()
            val cy = pillPanel.pillCenterY()
            val pillLeft = pillPanel.centerX - Spec.CONTROL_PILL_W / 2f
            val pitch = (Spec.CONTROL_PILL_W - 28f) / (icons.size - 1).coerceAtLeast(1)
            val insidePill = kotlin.math.abs(y - cy) <= Spec.CONTROL_PILL_H / 2f + 6f &&
                x >= pillLeft - 8f && x <= pillLeft + Spec.CONTROL_PILL_W + 8f
            if (insidePill) {
                val index = ((x - (pillLeft + 14f)) / pitch).roundToInt().coerceIn(0, icons.size - 1)
                Log.i(tag, "pill tap ${icons[index]} on ${pillPanel.id}")
                onPanelAction?.invoke(pillPanel, icons[index])
                return true
            }
        }

        val launcher = effective.launcher ?: return true

        val dxSwipe = x - downX
        val dySwipe = y - downY
        if (kotlin.math.abs(dxSwipe) > 60f && kotlin.math.abs(dxSwipe) > kotlin.math.abs(dySwipe) * 1.5f) {
            changePage(if (dxSwipe < 0) 1 else -1)
            return true
        }
        val tiles = launcher.tiles ?: LauncherCatalog.pageOne.tiles
        // Top pill: the middle glyph (mountain) opens the environment menu, the right glyph (grid)
        // opens the list of the user's own apps. The left glyph is drawn only: the reference never
        // shows it pressed, so nothing is invented for it.
        if (kotlin.math.abs(y - Spec.TOP_PILL_Y) <= Spec.TOP_PILL_H) {
            val gx = Spec.REF_W / 2f
            if (kotlin.math.abs(x - gx) <= 18f) {
                scene = scene.copy(envMenu = true)
                return true
            }
            if (kotlin.math.abs(x - (gx + 34f)) <= 16f) {
                onArrangeRequested?.invoke()
                return true
            }
        }

        // Palm button: the round button beside the lower left of the frame opens and closes the
        // launcher, and its glyph flips between X and a 2x2 grid with the launcher's state.
        launcher.palm?.let { palm ->
            val dx = x - palm.cx
            val dy = y - palm.cy
            val r = Spec.PALM_BUTTON / 2f + 14f
            if (dx * dx + dy * dy <= r * r) {
                val opening = launcher.alpha < 0.5f
                Log.i(tag, "palm tap opening=$opening")
                scene = scene.copy(
                    launcher = launcher.copy(
                        alpha = if (opening) 1f else 0f,
                        palm = palm.copy(launcherOpen = opening)
                    )
                )
                return true
            }
        }

        val slots = Gestures.launcherSlots(tiles.size)
        val radius = Spec.ICON_D / 2f + 10f
        tiles.forEachIndexed { index, tile ->
            val (cx, cy) = slots[index]
            val dx = x - cx
            val dy = y - cy
            if (dx * dx + dy * dy <= radius * radius) {
                val packageName = tile.packageName
                if (packageName != null) apps?.open(packageName) else onTileSelected?.invoke(tile)
                return true
            }
        }
        // The page arrow beside the pills turns to the next page, wrapping back after the last one.
        val chevronX = Spec.REF_W / 2f + (Spec.ACTION_PILL_W * 3f + 24f) / 2f + 22f
        val chevronDx = x - chevronX
        val chevronDy = y - Spec.ACTION_PILL_Y
        if (chevronDx * chevronDx + chevronDy * chevronDy <= 26f * 26f) {
            Log.i(tag, "page arrow")
            advancePage()
            return true
        }

        // Action pills: خروج, إضافة تطبيقات, فتح لوحة.
        val gap = 12f
        val totalW = Spec.ACTION_PILL_W * 3f + gap * 2f
        val startX = Spec.REF_W / 2f - totalW / 2f
        val inRow = kotlin.math.abs(y - Spec.ACTION_PILL_Y) <= Spec.ACTION_PILL_H
        if (inRow) {
            val arrangeLeft = startX + Spec.ACTION_PILL_W + gap
            val openLeft = startX + (Spec.ACTION_PILL_W + gap) * 2f
            when {
                x >= startX && x <= startX + Spec.ACTION_PILL_W -> onExitRequested?.invoke()
                x >= arrangeLeft && x <= arrangeLeft + Spec.ACTION_PILL_W -> onArrangeRequested?.invoke()
                x >= openLeft && x <= openLeft + Spec.ACTION_PILL_W -> onOpenPanel?.invoke()
            }
        }
        return true
    }

    companion object {
        /** Eight tiles per page: five on the first row, three on the second, wide enough for names. */
        const val TILES_PER_PAGE = 8
    }
}

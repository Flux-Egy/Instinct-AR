package ar.instinct.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import ar.instinct.core.Environments
import ar.instinct.core.Gestures
import ar.instinct.core.LauncherCatalog
import ar.instinct.core.LauncherPage
import ar.instinct.core.LauncherState
import ar.instinct.core.LauncherTile
import ar.instinct.core.Panel
import ar.instinct.core.Taskbar
import ar.instinct.core.PanelKind
import ar.instinct.core.PillIcon
import ar.instinct.core.Scene
import ar.instinct.core.ScenePainter
import ar.instinct.core.Spec
import ar.instinct.core.Touch
import ar.instinct.core.TouchTarget
import ar.instinct.core.Window
import ar.instinct.core.WindowStrips
import ar.instinct.core.withYawDegrees

/**
 * Draws the whole interface with the shared ScenePainter. In live mode the camera image sits behind
 * this view; in screenshot mode a neutral stand-in background is drawn here so captures are stable.
 */
class OverlayView(context: Context) : View(context) {

    private val painter = ScenePainter(glassEnabled = DeviceProfile.glassEnabled(context))
    private val tag = "InstinctTouch"
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * One painter adapter for the life of the view. It holds the decoded environment panoramas and a
     * scratch paint; a new one per frame decoded a panorama per frame and allocated a paint, a path
     * and two rects on every draw.
     */
    private val androidCanvas = AndroidCanvas().apply { assets = context.assets }

    var apps: AppRepository? = null
        set(value) {
            field = value
            androidCanvas.apps = value
        }
    var backdrop: BackdropBlur? = null
        set(value) {
            field = value
            androidCanvas.backdrop = value
        }

    /** Draw cost counters, filled by onDraw and read by the camera stats line. */
    var paintMillis: AtomicLong? = null
    var paintCount: AtomicLong? = null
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

    /** Fired by a taskbar slot, which brings a minimised window back. */
    var onTaskbarRestore: ((Window) -> Unit)? = null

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
    private var dragStartProgress = 0f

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

    // The scene after the yaw shift, kept between frames: recomputing it allocated a Scene and a
    // copy of every panel on each draw, and the sensor asks for a draw fifty times a second.
    private var paintedFrom: Scene? = null
    private var paintedYaw = 0f
    private var paintedEnvironment: String? = null
    private var painted: Scene? = null

    /** Releases the panoramas this view has decoded, so a trim-memory request can reclaim them. */
    fun clearCaches() {
        androidCanvas.clearCaches()
        painted = null
        paintedFrom = null
    }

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

    /** Starts a move, a resize or a scrub when the finger lands on a panel's or a window's chrome. */
    private fun beginDrag(target: TouchTarget, x: Float, y: Float) {
        if (target.kind == TouchTarget.Kind.WINDOW_DRAG) {
            val window = windowFor(target) ?: return
            // The drag start comes from the scene, not from the drawn scene: the drawn one has the yaw
            // shift applied, and the drag writes to the scene, so taking the shifted centre made every
            // press move the window by the yaw offset and look like a drag.
            val base = scene.desktop?.byId(window.id) ?: return
            drag = Drag.WINDOW
            dragPanelId = base.id
            dragStartX = x
            dragStartY = y
            dragStartCenterX = base.centerX
            dragStartCenterY = base.centerY
            Log.i(tag, "window drag start ${base.id} rect=${rectOf()}")
            return
        }
        val panel = panelFor(target) ?: return
        drag = when (target.kind) {
            TouchTarget.Kind.PANEL_HANDLE -> Drag.MOVE
            TouchTarget.Kind.PANEL_CORNER -> Drag.RESIZE
            TouchTarget.Kind.PANEL_MEDIA_BAR -> Drag.SCRUB
            else -> Drag.NONE
        }
        if (drag == Drag.NONE) return
        dragPanelId = panel.id
        dragStartX = x
        dragStartY = y
        dragStartCenterX = panel.centerX
        dragStartCenterY = panel.centerY
        dragStartLeft = panel.left
        dragStartTop = panel.top
        dragStartWidth = panel.width
        dragStartHeight = panel.height
        dragStartProgress = panel.progress
        setGrabbed(panel.id, true)
        Log.i(tag, "drag start $drag on ${panel.id} rect=${rectOf()}")
    }

    /** The grip lights up while it is held, so the panel says it is in the hand. */
    private fun setGrabbed(id: String, grabbed: Boolean) {
        val panels = scene.panels
        if (panels.none { it.id == id && it.handleGrabbed != grabbed }) return
        scene = scene.copy(panels = panels.map { if (it.id == id) it.copy(handleGrabbed = grabbed) else it })
    }

    private fun endDrag() {
        dragPanelId?.let { setGrabbed(it, false) }
        drag = Drag.NONE
        dragPanelId = null
        pressed = null
        invalidate()
    }

    /**
     * Applies the drag to the panel it started on, and only to that one: a drag used to grab whichever
     * panel happened to be focused, wherever the finger actually was. True when the panel changed.
     */
    private fun updateDrag(x: Float, y: Float): Boolean {
        if (drag == Drag.NONE) return false
        val id = dragPanelId ?: return false
        if (drag == Drag.WINDOW) {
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
        val dx = x - dragStartX
        val dy = y - dragStartY
        if (drag == Drag.SCRUB) {
            val panel = scene.panels.firstOrNull { it.id == id } ?: return false
            val left = panel.centerX - Spec.MEDIA_BAR_W / 2f
            val fraction = ((x - left) / Spec.MEDIA_BAR_W).coerceIn(0f, 1f)
            // Scrubbing moves the clip, not the panel: nothing to save and nothing to relayout
            // unless the clip actually moved.
            if (abs(fraction - dragStartProgress) < 0.004f) return false
            dragStartProgress = fraction
            onPanelScrub?.invoke(panel, fraction)
            return false
        }
        var changed = false
        val panels = scene.panels.map { panel ->
            if (panel.id != id) return@map panel
            val next = when (drag) {
                Drag.MOVE -> {
                    val margin = 12f
                    val cx = (dragStartCenterX + dx)
                        .coerceIn(panel.width / 2f - margin, Spec.REF_W - panel.width / 2f + margin)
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
                else -> panel
            }
            if (next != panel) changed = true
            next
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

    /** Returns true when the yaw actually moved, so the caller can skip work that would not change. */
    fun setYaw(degrees: Float): Boolean {
        if (kotlin.math.abs(degrees - yawDeg) < 0.1f) return false
        yawDeg = degrees
        invalidate()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val density = resources.displayMetrics.density
        val widthDp = if (density > 0f) w / density else Spec.REF_W
        minTargetRef = Touch.minTargetRef(widthDp)
        backgroundPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF2A2A2E.toInt(), 0xFF141416.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
    }

    /** The focused panel's rectangle in reference units, for the touch log. */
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

    /**
     * The scene the next frame will paint, with the head's turn applied.
     *
     * The paint and the real content views inside a window both read this. A page placed from the
     * unturned model stays on the glass while its frame turns away with the room, which is a page
     * sliding out of its own window.
     */
    fun paintedScene(): Scene {
        // Cached, because this runs on every draw and on every content placement: recomputing it made a
        // Scene and a copy of every panel each time.
        val cached = painted
        if (cached != null && paintedFrom === scene && paintedYaw == yawDeg &&
            paintedEnvironment === environment
        ) {
            return cached
        }
        // The turn is applied in both cases, and with the panel pixels-per-degree: with a room selected
        // this used to be withYawDegrees(0f) and only the room moved, so a page stayed put on the glass
        // while its frame turned away with the room, which the anchor check caught as 'the page did not
        // follow its frame'. A turn applied with a different pixels-per-degree puts a page and its frame
        // on different surfaces, which is why room's own copy of this was deleted.
        val turned = scene.withYawDegrees(yawDeg, ScenePainter.panelPixelsPerDegree()).copy(yawDeg = yawDeg)
        val next = if (environment == null) turned else turned.copy(environment = environment)
        paintedFrom = scene
        paintedYaw = yawDeg
        paintedEnvironment = environment
        painted = next
        return next
    }

    override fun onDraw(canvas: Canvas) {
        val drawStarted = android.os.SystemClock.uptimeMillis()
        if (drawStandInBackground && environment == null) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        }
        effective = paintedScene()
        drawnScene = effective
        logLauncherTiles(effective)
        androidCanvas.attach(canvas)
        painter.paint(
            androidCanvas,
            effective,
            width.toFloat(),
            height.toFloat()
        )
        drawPressFeedback(canvas)
        // What one whole overlay draw costs, so the camera stats can say whether drawing is what caps
        // the frame rate rather than the camera or the backdrop.
        paintMillis?.addAndGet(android.os.SystemClock.uptimeMillis() - drawStarted)
        paintCount?.incrementAndGet()
    }

    /** Draws the highlight on the control under the finger, over its painted box only. */
    private fun drawPressFeedback(canvas: Canvas) {
        val target = pressed ?: return
        if (width == 0) return
        val scale = width.toFloat() / Spec.REF_W
        val radius = min(16f, target.paintHeight / 2f) * scale
        val l = target.paintLeft * scale
        val t = target.paintTop * scale
        val r = target.paintRight * scale
        val b = target.paintBottom * scale
        pressPaint.style = Paint.Style.FILL
        pressPaint.color = PRESS_FILL
        canvas.drawRoundRect(l, t, r, b, radius, radius, pressPaint)
        pressPaint.style = Paint.Style.STROKE
        pressPaint.strokeWidth = max(1.5f, 2f * scale)
        pressPaint.color = PRESS_EDGE
        canvas.drawRoundRect(l, t, r, b, radius, radius, pressPaint)
    }

    private var downX = 0f
    private var downY = 0f

    /** Where the finger left the glass, so a target that needs a position (a track) can read it. */
    private var upX = 0f
    private var upY = 0f

    /** The control under the finger right now, lit up so a tap is acknowledged before it lands. */
    private var pressed: TouchTarget? = null

    /** 48 dp in reference pixels on this device: the smallest box a finger hits reliably. */
    var minTargetRef: Float = Touch.minTargetRef(411f)
        private set

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val scale = if (width == 0) 1f else width.toFloat() / Spec.REF_W
        val x = event.x / scale
        val y = event.y / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                val target = Touch.hit(drawnScene, x, y, minTargetRef, taskbar = Taskbar.strip())
                pressed = target
                Log.i(tag, "DOWN ${x.toInt()},${y.toInt()} target=${target?.id ?: "none"} rect=${rectOf()}")
                if (target != null) {
                    // The tick and the highlight start on touch down, not on release: release is
                    // where a control can still change its mind, and silence until then reads as a
                    // tap that did not land.
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    beginDrag(target, x, y)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag != Drag.NONE) {
                    val changed = updateDrag(x, y)
                    Log.i(tag, "MOVE ${x.toInt()},${y.toInt()} drag=$drag changed=$changed rect=${rectOf()}")
                    if (changed) invalidate()
                    return true
                }
                val held = pressed
                if (held != null && max(abs(x - downX), abs(y - downY)) > PRESS_SLOP) {
                    Log.i(tag, "press dropped by travel target=${held.id}")
                    pressed = null
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                Log.i(tag, "CANCEL drag=$drag rect=${rectOf()}")
                endDrag()
                return true
            }
            MotionEvent.ACTION_UP -> {
                upX = x
                upY = y
                val target = pressed
                if (drag != Drag.NONE) {
                    val wasWindow = drag == Drag.WINDOW
                    val draggedId = dragPanelId
                    val moved = updateDrag(x, y)
                    endDrag()
                    if (moved) {
                        Log.i(tag, "geometry settled rect=${rectOf()}")
                        onPanelGeometryChanged?.invoke()
                    } else if (wasWindow && draggedId != null) {
                        // A press on the drag strip that never moved is a tap on the window.
                        drawnScene.desktop?.byId(draggedId)?.let { raiseWindow(it) }

                    }
                    return true
                }
                pressed = null
                invalidate()
                Log.i(tag, "UP ${x.toInt()},${y.toInt()} target=${target?.id ?: "none"}")
                if (target != null && activate(target)) return true
                return swipePage(x, y)
            }
        }
        return true
    }

    /** The launcher page and alpha already written down, so the tiles are logged once per state. */
    private var loggedLauncher: String? = null

    /**
     * Writes down where each launcher tile was drawn, by id, for the same reason the strip geometry is
     * written down: a run then taps the numbers the app used instead of numbers typed into a script,
     * and a tile that moved cannot turn into a tap that quietly misses.
     */
    private fun logLauncherTiles(scene: Scene) {
        val launcher = scene.launcher ?: return
        val key = "${launcher.pageIndex}:${launcher.alpha}:${launcher.tiles?.size ?: -1}"
        if (key == loggedLauncher) return
        loggedLauncher = key
        val page = launcher.tiles?.let { LauncherPage(it) }
            ?: LauncherCatalog.pages[launcher.pageIndex.coerceIn(0, LauncherCatalog.pages.size - 1)]
        val slots = Gestures.launcherSlots(page.tiles.size)
        val text = page.tiles.mapIndexed { index, tile ->
            val slot = slots.getOrNull(index) ?: return@mapIndexed ""
            "$index:${tile.id}:${slot.first.toInt()},${slot.second.toInt()}"
        }.filter { it.isNotEmpty() }.joinToString(" ")
        Log.i(tag, "launcher tiles $text alpha=${launcher.alpha} page=${launcher.pageIndex}")
    }

    /** Runs the control that was released. False means the release was not an action after all. */
    private fun activate(target: TouchTarget): Boolean {
        when (target.kind) {
            TouchTarget.Kind.ENV_SLOT -> {
                val id = target.id.removePrefix("env:")
                Log.i(tag, "env slot $id")
                onEnvironmentSelected?.invoke(id)
                return true
            }
            TouchTarget.Kind.ENV_DISMISS -> {
                Log.i(tag, "env menu dismissed")
                scene = scene.copy(envMenu = false)
                return true
            }
            TouchTarget.Kind.PALM -> {
                togglePalm()
                return true
            }
            TouchTarget.Kind.TOP_GLYPH -> {
                when (target.id) {
                    "top:env" -> {
                        Log.i(tag, "top glyph env")
                        scene = scene.copy(envMenu = true)
                        return true
                    }
                    "top:apps" -> {
                        Log.i(tag, "top glyph apps")
                        onArrangeRequested?.invoke()
                        return true
                    }
                }
                return false
            }
            TouchTarget.Kind.ACTION_PILL -> {
                Log.i(tag, "action ${target.id}")
                when (target.id) {
                    "pill:exit" -> onExitRequested?.invoke()
                    "pill:arrange" -> onArrangeRequested?.invoke()
                    "pill:open" -> onOpenPanel?.invoke()
                }
                return true
            }
            TouchTarget.Kind.PAGE_ARROW -> {
                Log.i(tag, "page arrow")
                advancePage()
                return true
            }
            TouchTarget.Kind.TILE -> {
                val index = target.id.removePrefix("tile:").toIntOrNull() ?: return false
                tapTile(index)
                return true
            }
            TouchTarget.Kind.PANEL_PILL_GLYPH -> {
                val panel = panelFor(target) ?: return false
                val icon = Touch.pillIconOf(target.id) ?: return false
                Log.i(tag, "pill tap $icon on ${panel.id}")
                onPanelAction?.invoke(panel, icon)
                return true
            }
            TouchTarget.Kind.WINDOW_GLYPH -> {
                val window = windowFor(target) ?: return false
                val icon = Touch.pillIconOf(target.id) ?: return false
                Log.i(tag, "window pill $icon on ${window.id}")
                onWindowAction?.invoke(window, icon)
                return true
            }
            TouchTarget.Kind.WINDOW_CLOSE -> {
                val window = windowFor(target) ?: return false
                Log.i(tag, "window close ${window.id}")
                onWindowClose?.invoke(window)
                return true
            }
            TouchTarget.Kind.WINDOW_TAB -> {
                val window = windowFor(target) ?: return false
                val index = Touch.tabIndexOf(target.id) ?: return false
                raiseWindow(window)
                Log.i(tag, "window tab $index on ${window.id}")
                onWindowTab?.invoke(window, index)
                return true
            }
            TouchTarget.Kind.WINDOW_TAB_CLOSE -> {
                val window = windowFor(target) ?: return false
                Log.i(tag, "window tab close ${window.selectedTab} on ${window.id}")
                onWindowTabClose?.invoke(window, window.selectedTab)
                return true
            }
            TouchTarget.Kind.WINDOW_CONTROL -> {
                val window = windowFor(target) ?: return false
                val icon = Touch.pillIconOf(target.id) ?: return false
                Log.i(tag, "window control $icon on ${window.id}")
                onWindowAction?.invoke(window, icon)
                return true
            }
            TouchTarget.Kind.WINDOW_TRACK -> {
                // The track asks where along it the finger landed, so the point is projected back into
                // the window's own space first: a turned window's track is not a rectangle on the glass.
                val window = windowFor(target) ?: return false
                val bar = drawnScene.chrome.bottomSlotRect(window) ?: return false
                val point = target.space?.toWindow(upX, upY) ?: floatArrayOf(upX, upY)
                val fraction = WindowStrips.hitTrack(window, bar, point[0], point[1]) ?: return false
                Log.i(tag, "window track $fraction on ${window.id}")
                onWindowTrack?.invoke(window, fraction)
                return true
            }
            TouchTarget.Kind.WINDOW_DRAG, TouchTarget.Kind.WINDOW_BODY, TouchTarget.Kind.WINDOW_CONTENT -> {
                val window = windowFor(target) ?: return false
                raiseWindow(window)
                return true
            }
            TouchTarget.Kind.TASKBAR_SLOT -> {
                val id = Touch.windowIdOf(target.id) ?: return false
                val window = drawnScene.desktop?.byId(id) ?: return false
                // A slot for a window that is already up brings it to the front; one for a minimised
                // window brings it back. Both are the same promise: the slot is the window's way in.
                if (window.minimized) {
                    Log.i(tag, "taskbar restore ${window.id}")
                    onTaskbarRestore?.invoke(window)
                } else {
                    Log.i(tag, "taskbar raise ${window.id}")
                    raiseWindow(window)
                }
                return true
            }
            TouchTarget.Kind.PANEL_BODY -> {
                val panel = panelFor(target) ?: return false
                focusPanel(panel.id)
                Log.i(tag, "panel body ${panel.id}")
                return true
            }
            else -> return false
        }
    }

    /** The palm button opens and closes the launcher, and its glyph follows the launcher's state. */
    private fun togglePalm() {
        val launcher = scene.launcher ?: return
        val palm = launcher.palm ?: return
        val opening = launcher.alpha < 0.5f
        Log.i(tag, "palm tap opening=$opening")
        scene = scene.copy(
            launcher = launcher.copy(
                alpha = if (opening) 1f else 0f,
                palm = palm.copy(launcherOpen = opening)
            )
        )
    }

    private fun tapTile(index: Int) {
        val launcher = drawnScene.launcher ?: return
        val page = launcher.tiles?.let { LauncherPage(it) }
            ?: LauncherCatalog.pages[launcher.pageIndex.coerceIn(0, LauncherCatalog.pages.size - 1)]
        val tile = page.tiles.getOrNull(index) ?: return
        Log.i(tag, "tile ${tile.id}")
        val packageName = tile.packageName
        if (packageName != null) apps?.open(packageName) else onTileSelected?.invoke(tile)
    }

    private fun focusPanel(id: String) {
        val panels = scene.panels
        if (panels.none { it.id == id && !it.focused }) return
        scene = scene.copy(panels = panels.map { it.copy(focused = it.id == id) })
    }

    /** The window a window target belongs to. */
    private fun windowFor(target: TouchTarget): Window? {
        val id = Touch.windowIdOf(target.id) ?: return null
        return drawnScene.desktop?.byId(id)
    }

    /** A tap on a window brings it forward, which is what a tap on a window means. */
    private fun raiseWindow(window: Window) {
        val desktop = scene.desktop ?: return
        if (desktop.isFocused(window.id)) return
        Log.i(tag, "window raise ${window.id}")
        scene = scene.copy(desktop = desktop.raise(window.id))
    }

    /** The panel a chrome target belongs to. */
    private fun panelFor(target: TouchTarget): Panel? {
        val id = Touch.panelIdOf(target.id) ?: return null
        return drawnScene.panels.firstOrNull { it.id == id }
    }

    /** Swipe left and right to change launcher page; a swipe is a gesture, not a target. */
    private fun swipePage(x: Float, y: Float): Boolean {
        val launcher = drawnScene.launcher ?: return true
        if (launcher.alpha < 0.5f) return true
        val dx = x - downX
        val dy = y - downY
        if (abs(dx) > 60f && abs(dx) > abs(dy) * 1.5f) {
            Log.i(tag, "page swipe")
            changePage(if (dx < 0) 1 else -1)
        }
        return true
    }

    /**
     * The panel chrome a real content view would otherwise swallow. A drag on the grip or the corner
     * has to start under the finger, and on a web panel most of that strip sits under the page, so the
     * activity hands those touches here before the page can claim them.
     */
    fun chromeTargetAt(px: Float, py: Float): TouchTarget? {
        if (width == 0) return null
        val scale = width.toFloat() / Spec.REF_W
        val target = Touch.hit(drawnScene, px / scale, py / scale, minTargetRef, taskbar = Taskbar.strip()) ?: return null
        return if (target.kind in CHROME_KINDS) target else null
    }

    companion object {
        /** Eight tiles per page: five on the first row, three on the second, wide enough for names. */
        const val TILES_PER_PAGE = 8

        /** A press is a white wash over the control, the same weight the reference uses for a grab. */
        private const val PRESS_FILL = 0x33FFFFFF

        private const val PRESS_EDGE = 0x8CFFFFFF.toInt()

        /** How far a finger may travel before a press stops being a press. */
        private const val PRESS_SLOP = 24f

        /** Panel chrome the activity routes here before a web page or video can take it. */
        private val CHROME_KINDS = setOf(
            TouchTarget.Kind.PANEL_HANDLE,
            TouchTarget.Kind.PANEL_CORNER,
            TouchTarget.Kind.PANEL_MEDIA_BAR,
            TouchTarget.Kind.PANEL_PILL_GLYPH,
            TouchTarget.Kind.WINDOW_DRAG,
            TouchTarget.Kind.WINDOW_GLYPH,
            TouchTarget.Kind.WINDOW_CLOSE
        )
    }
}

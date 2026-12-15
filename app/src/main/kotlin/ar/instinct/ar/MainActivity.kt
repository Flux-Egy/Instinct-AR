package ar.instinct.ar

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import ar.instinct.core.Desktop
import ar.instinct.core.Fixtures
import ar.instinct.core.Frame2
import ar.instinct.core.HudState
import ar.instinct.core.LightBarChrome
import ar.instinct.core.LauncherTile
import ar.instinct.core.Panel
import ar.instinct.core.PanelKind
import ar.instinct.core.PillIcon
import ar.instinct.core.Spec
import ar.instinct.core.Taskbar
import ar.instinct.core.ChromeTokens
import ar.instinct.core.Window
import ar.instinct.core.WindowKind
import ar.instinct.core.WindowShape
import ar.instinct.core.WindowStrips

/**
 * Single activity. Modes:
 *  - live: rear camera fills the frame, the interface is drawn over it, and camera frames feed the
 *    frosted-glass backdrop.
 *  - screenshot: an intent extra "scene" (and optionally "env") selects a fixed scene so the same UI
 *    can be captured deterministically on an emulator. Screenshot mode is a capture aid, not a claim
 *    that the camera or hand tracking works.
 */
class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var overlay: OverlayView
    private lateinit var previewView: PreviewView
    private lateinit var panelContent: PanelContentView
    private lateinit var addressBar: AddressBarView
    private var sensorManager: SensorManager? = null
    private var baseAzimuth: Float? = null
    private var sceneName: String? = null
    private var envName: String? = null
    /** Capture aids: a page, a clip or a package to open, so CI can drive the failure paths too. */
    private var urlArg: String? = null
    private var assetArg: String? = null
    private var packageArg: String? = null

    private lateinit var apps: AppRepository
    private lateinit var addedApps: AddedApps
    private lateinit var arrangement: ArrangementStore
    private lateinit var videoContent: VideoPanelView
    private var expandedFrom: Panel? = null
    private val backdrop = BackdropBlur()

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startCamera()
        } else {
            Log.w(TAG, "camera permission denied; interface still draws")
            showCameraNotice()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashCapture()
        try {
            startInterface()
        } catch (error: Throwable) {
            showStartupFailure(error)
        }
    }

    /**
     * Writes an uncaught failure to a file on the device before the process dies, so a launch crash
     * on a phone can be read back instead of guessed at.
     */
    private fun installCrashCapture() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                java.io.File(filesDir, "last-crash.txt").writeText(
                    "thread: ${thread.name}\ndevice: ${Build.MANUFACTURER} ${Build.MODEL}, API ${Build.VERSION.SDK_INT}\n" +
                        "app: $packageName\n\n" +
                        Log.getStackTraceString(error)
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** If startup fails, show the trace on screen instead of closing with nothing to go on. */
    private fun showStartupFailure(error: Throwable) {
        Log.e(TAG, "startup failure", error)
        val view = android.widget.TextView(this).apply {
            setTextColor(android.graphics.Color.WHITE)
            textSize = 11f
            setPadding(24, 80, 24, 24)
            text = "STARTUP FAILURE\n\n" + Log.getStackTraceString(error)
        }
        setContentView(android.widget.ScrollView(this).apply { addView(view) })
    }

    private fun startInterface() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Full-bleed passthrough: the interface owns the whole frame, with no system bars.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        sceneName = intent?.getStringExtra(EXTRA_SCENE)
        envName = intent?.getStringExtra(EXTRA_ENV)
        urlArg = intent?.getStringExtra(EXTRA_URL)
        assetArg = intent?.getStringExtra(EXTRA_ASSET)
        packageArg = intent?.getStringExtra(EXTRA_PKG)

        Log.i(TAG, "startup: repositories")
        apps = AppRepository(this)
        addedApps = AddedApps(this)
        arrangement = ArrangementStore(this)

        val root = TouchRoot(this)
        previewView = PreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        overlay = OverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            this.apps = this@MainActivity.apps
            this.backdrop = this@MainActivity.backdrop
            this.userTiles = this@MainActivity.apps.launcherTiles(addedApps.packages())
            this.onArrangeRequested = { showAppPicker() }
            this.onTileSelected = { tile -> openForTile(tile) }
            this.onOpenPanel = { openWindow(WindowKind.WEB, url = "https://www.google.com") }
            this.onPanelAction = { panel, icon -> handlePanelAction(panel, icon) }
            this.onWindowAction = { window, icon -> handleWindowAction(window, icon) }
            this.onWindowTab = { window, index -> selectTab(window, index) }
            this.onWindowTabClose = { window, index -> closeTab(window, index) }
            this.onWindowTrack = { window, fraction ->
                Log.i(TAG, "track seek ${(fraction * 100).toInt()}% on ${window.id}")
                videoContent.seekToFraction(fraction)
            }
            this.onWindowClose = { window -> closeWindow(window) }
            this.onTaskbarRestore = { window -> restoreWindow(window) }
            this.onExitRequested = { finish() }
            this.onPanelScrub = { _, fraction ->
                Log.i(TAG, "scrub to ${(fraction * 100).toInt()}%")
                videoContent.seekToFraction(fraction)
            }
            this.onPanelGeometryChanged = {
                syncPanelContent()
                this.scene.panels.firstOrNull { it.contentUrl != null }?.let { arrangement.save(it) }
            }
            this.onEnvironmentSelected = { id ->
                // The room slot means the live camera, not a panorama.
                this.environment = if (id == "room") null else id
                this.scene = this.scene.copy(envMenu = false)
            }
        }
        addressBar = AddressBarView(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            visibility = View.GONE
        }
        panelContent = PanelContentView(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            visibility = View.GONE
        }
        videoContent = VideoPanelView(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            visibility = View.GONE
        }
        // A page or a clip covers its window's whole content rectangle, so a finger on it never reaches
        // the overlay's hit test. Without this, a window you are not looking at could only be brought
        // forward by its pill or its tabs, which is not what a tap on a window means. The press is
        // reported and not consumed, so the page still scrolls and the clip still scrubs.
        panelContent.setOnTouchListener { _, event -> noteContentPress(event, panelContent, ::pageWindow) }
        videoContent.setOnTouchListener { _, event -> noteContentPress(event, videoContent, ::clipWindow) }
        root.addView(previewView)
        root.addView(overlay)
        // The page sits above the painter so it is visible and scrollable; the panel chrome is inset
        // clear of it, which leaves the handle, the bracket and the pill on the overlay for dragging.
        root.addView(addressBar)
        root.addView(panelContent)
        root.addView(videoContent)
        setContentView(root)
        // Set after the views exist: the address bar is told every address the page reaches, so it
        // follows a link the user taps as well as a tab the user picks.
        panelContent.onUrlChanged = { url ->
            addressBar.show(url, overlay.scene.chrome.id == "light-bar")
        }
        // The first sync in openWebPanel can run before the overlay has a width, so the page is
        // hidden then. The overlay's first layout, and every later one, brings it back.
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncPanelContent() }
        Log.i(TAG, "startup: views attached")

        if (envName != null) {
            overlay.environment = envName
            overlay.drawStandInBackground = false
            overlay.scene = Fixtures.byName(sceneName ?: "launcher")
        } else if (sceneName != null) {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.byName(sceneName)
        } else {
            overlay.scene = Fixtures.launcher
            requestCamera()
        }
        Log.i(TAG, "startup: scene=${sceneName ?: "live"} env=${envName ?: "none"}")
        sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager

        if (sceneName == "webpanel") {
            // Capture aid: open a real page in a panel so CI can screenshot live content. The URL
            // extra lets CI reach the loading and error states on purpose.
            overlay.scene = Fixtures.launcher
            overlay.post { openWebPanel(urlArg ?: "https://example.com") }
        }

        if (sceneName == "videopanel") {
            // Capture aid: a panel playing the clip that ships with the app. The asset extra lets
            // CI reach the panel's own failure state on purpose.
            overlay.scene = Fixtures.launcher
            overlay.post { openVideoPanel(assetArg ?: VIDEO_ASSET) }
        }

        if (sceneName == "addapps") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { showAppPicker() }
        }

        // Capture aid: the window system with real content inside it, in each chrome style.
        if (sceneName == "windowscroll") {
            // Capture aid: a page taller than its window, so CI can prove the page scrolls inside the
            // window and the window itself does not move.
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { openWindow(WindowKind.WEB, url = "file:///android_asset/pages/scroll.html") }
        }
        if (sceneName == "windowlight") {
            // Capture aid: one light window at its default rectangle, so the title bar and the close
            // button are at coordinates a capture can name exactly.
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher.copy(chrome = LightBarChrome)
            overlay.post { openWindow(WindowKind.WEB, url = "https://example.com") }
        }
        if (sceneName == "windows") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { openWindow(WindowKind.WEB, url = "https://example.com") }
        }
        if (sceneName == "windows-two") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post {
                openWindow(WindowKind.VIDEO, asset = VIDEO_ASSET)
                openWindow(WindowKind.WEB, url = "https://example.com")
            }
        }
        if (sceneName == "windows-light") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher.copy(chrome = LightBarChrome)
            overlay.post {
                openWindow(WindowKind.VIDEO, asset = VIDEO_ASSET)
                openWindow(WindowKind.WEB, url = "https://example.com")
            }
        }

        // Capture aid: three windows, two of them carrying the same title, so the strip has to say
        // which is which and a slot has to bring the window behind them to the front.
        if (sceneName == "taskbar") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post {
                // Two windows of the same kind and one of another: the strip lists them in stacking
                // order with no labels, so the two identical glyphs are told apart by the plated slot
                // and by which window a tap raises.
                openWindow(WindowKind.WEB, url = "https://example.com")
                openWindow(WindowKind.WEB, appId = "short", url = "https://example.com")
                openWindow(WindowKind.VIDEO, asset = VIDEO_ASSET)
                // Staggered on purpose: opened one after another they land almost on top of each other,
                // and then the strip's numerals point at slots that look like a single window.
                overlay.scene.desktop?.let { desktop ->
                    val placed = desktop
                        .place("win-clip", 150f, 200f)
                        .place("win-browser", 330f, 560f)
                        .place("win-short", 240f, 800f)
                    overlay.scene = overlay.scene.copy(desktop = placed)
                }
            }
        }

        // Capture aid: an expanded window, with the head straight and then turned. Two scenes rather
        // than one timed scene, so a capture never races the emulator's delay. An expanded window
        // covers most of the glass, and these two frames are how the build shows it is still standing
        // in the room: the turn moves it fifty pixels, the same as any other window.
        if (sceneName == "windowturn" || sceneName == "windowturn-turned") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            val turn = if (sceneName == "windowturn-turned") TURN_DEGREES else 0f
            overlay.post {
                openWindow(WindowKind.WEB, url = "https://example.com")
                overlay.postDelayed({
                    overlay.scene.desktop?.focused()?.let { handleWindowAction(it, PillIcon.EXPAND) }
                    overlay.setYaw(turn)
                    syncPanelContent()
                    val painted = overlay.paintedScene().desktop?.focused()
                    val rect = painted?.let {
                        "${it.left.toInt()},${it.top.toInt()},${it.right.toInt()},${it.bottom.toInt()}"
                    } ?: "none"
                    Log.i(TAG, "turn yaw=$turn window ${painted?.id ?: "none"} $rect")
                }, 900)
            }
        }
    }

    /** Tiles whose app is portrait by nature, so they open in the phone-shaped window. */
    private val portraitApps = setOf("short", "photos-social")

    /** Catalogue tiles that open a real page in a panel. */
    private val webTargets = mapOf(
        "browser" to "https://www.google.com",
        "short" to "https://www.tiktok.com",
        "photos-social" to "https://www.instagram.com",
        "chat" to "https://gemini.google.com"
    )

    /**
     * A launcher tile opens an app in a window: a page, the clip, or an app of its own. This is the
     * one path through the interface now, so a tap on a tile puts a window in the room that the pill
     * drives, the title bar drags and the close control closes.
     */
    private fun openForTile(tile: LauncherTile) {
        val url = webTargets[tile.id]
        // A social or short-video app is portrait by nature, which is why the clips carry both a
        // wide window and a phone-shaped one; a page or a clip opens wide.
        val shape = if (tile.id in portraitApps) WindowShape.TALL else WindowShape.WIDE
        when {
            tile.id == "video" -> openWindow(WindowKind.VIDEO, asset = VIDEO_ASSET, appId = tile.id, title = tile.label)
            url != null -> openWindow(WindowKind.WEB, url = url, appId = tile.id, title = tile.label, shape = shape)
            else -> openWindow(WindowKind.APP, appId = tile.id, title = tile.label, shape = shape)
        }
    }

    /** True while the rest of a gesture that only raised a window is being swallowed. */
    private var swallowContentGesture = false

    /** The window a page view belongs to, so a press on the page can raise it. */
    private fun pageWindow(): Window? {
        val desktop = overlay.scene.desktop ?: return null
        val visible = desktop.visible()
        return desktop.focused()?.takeIf { it.kind == WindowKind.WEB }
            ?: visible.lastOrNull { it.kind == WindowKind.WEB }
    }

    /** The window a clip view belongs to. */
    private fun clipWindow(): Window? {
        val desktop = overlay.scene.desktop ?: return null
        val visible = desktop.visible()
        return desktop.focused()?.takeIf { it.kind == WindowKind.VIDEO }
            ?: visible.lastOrNull { it.kind == WindowKind.VIDEO }
    }

    /**
     * A press on a page or a clip raises the window that hosts it, the way a tap on any window does.
     * It is a listener rather than part of the hit test because the view that receives the finger is a
     * real Android view over the overlay, and the overlay never hears about that press.
     */
    private fun noteContentPress(event: MotionEvent, view: View, owner: () -> Window?): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (view.visibility != View.VISIBLE) return false
                val window = owner() ?: return false
                val desktop = overlay.scene.desktop ?: return false
                if (desktop.isFocused(window.id)) {
                    // The window is already the one being used, so the press belongs to the page.
                    swallowContentGesture = false
                    return false
                }
                // The first press on a window that is not the focused one raises it and stops there.
                // Passing it on as well would follow whatever link happened to be under the finger,
                // which is the click-through a desktop avoids by consuming the first click.
                overlay.scene = overlay.scene.copy(desktop = desktop.raise(window.id))
                swallowContentGesture = true
                Log.i(TAG, "window raise ${window.id} consumed=true")
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val swallow = swallowContentGesture
                swallowContentGesture = false
                return swallow
            }
            else -> return swallowContentGesture
        }
    }

    /** Opens a real web page inside a floating panel over the room. */
    private fun openWebPanel(url: String) {
        // A scene capture always starts from the same rectangle so captures stay comparable; the
        // live app reopens the panel where the user left it.
        val saved = if (sceneName == null) arrangement.load() else null
        val panel = Panel(
            id = "web",
            kind = PanelKind.WEB,
            centerX = saved?.centerX ?: (Spec.REF_W / 2f),
            centerY = saved?.centerY ?: 430f,
            width = saved?.width ?: 520f,
            height = saved?.height ?: 330f,
            focused = true,
            curved = true,
            barActive = true,
            contentUrl = url
        )
        // The launcher gives the frame up when a panel opens: tiles must never sit on panel content.
        overlay.scene = overlay.scene.copy(panels = listOf(panel), launcher = null)
        panelContent.show(url)
        overlay.post { syncPanelContent() }
    }

    /**
     * Keeps the real content views on top of whatever hosts them: the focused window's content area
     * when a desktop is open, otherwise the panel the painter drew, including the yaw shift.
     */
    private fun syncPanelContent() {
        // The painted scene, not the model: with the head turned the model's windows are fifty pixels
        // from where they are drawn, and a page placed from the model would sit on the glass while its
        // frame turned away.
        val painted = overlay.paintedScene()
        val desktop = painted.desktop
        if (desktop != null) {
            val chrome = painted.chrome
            val visible = desktop.visible()
            val page = desktop.focused()?.takeIf { it.kind == WindowKind.WEB }
                ?: visible.lastOrNull { it.kind == WindowKind.WEB }
            val clip = desktop.focused()?.takeIf { it.kind == WindowKind.VIDEO }
                ?: visible.lastOrNull { it.kind == WindowKind.VIDEO }
            val pageRect = page?.let { chrome.contentRect(it) }
            if (pageRect != null) {
                // The address bar takes a band off the top of the content rectangle and the page
                // gets the rest, which is the order the reference's browser window shows: tabs,
                // address, page.
                val bar = Frame2(
                    pageRect.left + 4f, pageRect.top + 4f,
                    pageRect.right - 4f, pageRect.top + 4f + ADDRESS_H
                )
                placeContent(addressBar, bar, "address bar", 0f, 0f)
                placeContent(panelContent, Frame2(pageRect.left, bar.bottom + 2f, pageRect.right, pageRect.bottom), "window page", 1f, 1f)
                addressBar.show(page?.contentUrl ?: "", chrome.id == "light-bar")
            } else {
                addressBar.visibility = View.GONE
                placeContent(panelContent, null, "window page", 1f, 1f)
            }
            placeContent(videoContent, clip?.let { chrome.contentRect(it) }, "window clip", 1f, 1f)
            return
        }
        val panels = overlay.scene.panels
        placeContent(
            panelContent,
            panels.firstOrNull { it.contentUrl != null }?.frame,
            "panel content", 4f, 14f
        )
        placeContent(
            videoContent,
            panels.firstOrNull { it.kind == PanelKind.VIDEO }?.frame,
            "video content", 4f, 14f
        )
    }

    /** Puts a real content view exactly over the rectangle the painter drew for it. */
    private fun placeContent(view: View, rect: Frame2?, label: String, sideInsetRef: Float, bottomInsetRef: Float) {
        if (rect == null || overlay.width == 0) {
            view.visibility = View.GONE
            return
        }
        val scale = overlay.width / Spec.REF_W
        val sideInset = (sideInsetRef * scale).toInt()
        val bottomInset = (bottomInsetRef * scale).toInt()
        val width = (rect.width * scale).toInt() - sideInset * 2
        val height = (rect.height * scale).toInt() - sideInset - bottomInset
        val left = (rect.left * scale).toInt() + sideInset
        val top = (rect.top * scale).toInt() + sideInset
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val current = view.layoutParams as? FrameLayout.LayoutParams
        // Only touch the layout when something actually moved. Assigning the same params back makes
        // the parent lay out again, which called this again, which laid out again: a relayout storm.
        if (current == null || current.width != w || current.height != h ||
            current.leftMargin != left || current.topMargin != top
        ) {
            val params = FrameLayout.LayoutParams(w, h)
            params.leftMargin = left
            params.topMargin = top
            view.layoutParams = params
            Log.i(TAG, "$label ${w}x$h at $left,$top")
        }
        if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
    }

    /** Opens the clip that ships with the app inside a floating panel. */
    private fun openVideoPanel(asset: String) {
        val saved = if (sceneName == null) arrangement.load() else null
        val panel = Panel(
            id = "clip",
            kind = PanelKind.VIDEO,
            centerX = saved?.centerX ?: (Spec.REF_W / 2f),
            centerY = saved?.centerY ?: 430f,
            width = saved?.width ?: 480f,
            height = saved?.height ?: 300f,
            focused = true,
            barActive = true,
            playing = true
        )
        overlay.scene = overlay.scene.copy(panels = listOf(panel), launcher = null)
        videoContent.onProgress = { position, duration, playing ->
            val panels = overlay.scene.panels
            val current = panels.firstOrNull { it.kind == PanelKind.VIDEO }
            if (current != null) {
                val progress = if (duration > 0) position.toFloat() / duration else 0f
                val next = current.copy(
                    progress = progress,
                    playing = playing,
                    muted = videoContent.isMuted()
                )
                if (next != current) {
                    overlay.scene = overlay.scene.copy(
                        panels = panels.map { if (it.id == current.id) next else it }
                    )
                }
            }
        }
        videoContent.show(asset)
        overlay.removeCallbacks(progressTick)
        overlay.post(progressTick)
        syncPanelContent()
    }

    private val progressTick = object : Runnable {
        override fun run() {
            videoContent.publish()
            overlay.postDelayed(this, 500)
        }
    }

    /** Runs a glyph from the focused panel's control pill. */
    private fun handlePanelAction(panel: Panel, icon: PillIcon) {
        Log.i(TAG, "panel action $icon on ${panel.id}")
        when (icon) {
            PillIcon.CLOSE -> closePanel()
            PillIcon.BACK -> if (!panelContent.goBack()) closePanel()
            PillIcon.RELOAD -> panelContent.reload()
            PillIcon.PLAY, PillIcon.PAUSE -> videoContent.togglePlay()
            PillIcon.REWIND -> videoContent.seekBy(-10_000)
            PillIcon.FORWARD -> videoContent.seekBy(10_000)
            PillIcon.MUTE, PillIcon.VOLUME -> videoContent.setMuted(!videoContent.isMuted())
            PillIcon.EXPAND -> setPanelExpanded(true)
            PillIcon.COLLAPSE -> setPanelExpanded(false)
        }
        syncPanelContent()
    }

    /** Expands the focused panel to most of the frame, and puts it back where it was. */
    private fun setPanelExpanded(expand: Boolean) {
        val panels = overlay.scene.panels
        val panel = panels.firstOrNull { it.focused } ?: return
        val next = if (expand) {
            if (expandedFrom == null) expandedFrom = panel
            panel.copy(
                centerX = Spec.REF_W / 2f,
                centerY = Spec.REF_H / 2f - 40f,
                width = Spec.REF_W - 40f,
                height = Spec.REF_H - 300f
            )
        } else {
            expandedFrom ?: return
        }
        if (!expand) expandedFrom = null
        overlay.scene = overlay.scene.copy(panels = panels.map { if (it.id == panel.id) next else it })
    }

    /** Takes the panel away and gives the launcher its frame back. */
    private fun closePanel() {
        overlay.removeCallbacks(progressTick)
        videoContent.release()
        panelContent.clear()
        expandedFrom = null
        overlay.scene = overlay.scene.copy(panels = emptyList(), launcher = Fixtures.launcher.launcher)
        syncPanelContent()
    }

    /** Lists the apps on the device so the user can put his own into the launcher. */
    private fun showAppPicker() {
        val installed = apps.launchableApps()
        if (installed.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("إضافة تطبيقات")
                .setMessage("لا توجد تطبيقات متاحة على هذا الجهاز.")
                .setPositiveButton("إغلاق", null)
                .show()
            return
        }
        // Icons for a hundred apps take a moment; warm the cache off the main thread first.
        Thread {
            installed.forEach { apps.icon(it.packageName) }
        }.start()

        Log.i(TAG, "picker items ${installed.size}")
        val pinned = addedApps.packages().toMutableList()
        val list = android.widget.ListView(this)
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = installed.size
            override fun getItem(position: Int) = installed[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup?): android.view.View {
                val row = convertView as? android.widget.LinearLayout ?: android.widget.LinearLayout(this@MainActivity).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    setPadding(36, 22, 36, 22)
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    addView(android.widget.ImageView(this@MainActivity).apply {
                        layoutParams = android.widget.LinearLayout.LayoutParams(96, 96)
                        id = 1
                    })
                    addView(android.widget.TextView(this@MainActivity).apply {
                        id = 2
                        textSize = 17f
                        setTextColor(android.graphics.Color.WHITE)
                        setPadding(28, 0, 0, 0)
                    })
                }
                val entry = installed[position]
                val icon = row.findViewById<android.widget.ImageView>(1)
                val bitmap = apps.icon(entry.packageName)
                if (bitmap != null) icon.setImageBitmap(bitmap) else icon.setImageDrawable(null)
                val label = row.findViewById<android.widget.TextView>(2)
                label.text = if (entry.packageName in pinned) "✓  ${entry.label}" else entry.label
                return row
            }
        }
        list.adapter = adapter
        val dialog = AlertDialog.Builder(this)
            .setTitle("إضافة تطبيقات")
            .setView(list)
            .setNegativeButton("إغلاق", null)
            .create()
        list.setOnItemClickListener { _, _, position, _ ->
            val packageName = installed[position].packageName
            if (packageName in pinned) {
                addedApps.remove(packageName)
                pinned.remove(packageName)
            } else {
                addedApps.add(packageName)
                pinned.add(packageName)
            }
            overlay.userTiles = apps.launcherTiles(addedApps.packages())
            adapter.notifyDataSetChanged()
            Log.i(TAG, "picker pick $packageName pinned=${packageName in pinned} total=${addedApps.packages().size}")
        }
        dialog.show()
    }

    /**
     * Sends a touch that lands on chrome straight to the overlay. A real content view sits above the
     * painter inside a window or a panel, so without this it would take the grip strip the drag needs
     * and a window could only be moved from the few pixels the page did not cover.
     */
    private inner class TouchRoot(context: Context) : FrameLayout(context) {
        private var toOverlay = false

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                toOverlay = this@MainActivity.overlay.chromeTargetAt(event.x, event.y) != null
            }
            if (toOverlay) {
                val handled = this@MainActivity.overlay.dispatchTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    toOverlay = false
                }
                return handled
            }
            return super.dispatchTouchEvent(event)
        }
    }

    // ---------------------------------------------------------------- windows

    /**
     * Where a window opens, in reference pixels: centre x, centre y, width, height. The wide shape is
     * the measured 500 x 285 from 07 00:08; the phone shape is the 290 x 500 portrait window that
     * holds an app which is portrait by nature.
     */
    private fun defaultRect(kind: WindowKind, shape: WindowShape): FloatArray = when (kind) {
        WindowKind.WEB -> if (shape == WindowShape.TALL) {
            floatArrayOf(170f, 300f, ChromeTokens.TALL_W, ChromeTokens.TALL_H)
        } else {
            floatArrayOf(288f, 600f, ChromeTokens.WIDE_W, ChromeTokens.WIDE_H)
        }
        // The clip sits well above the page window: with the clip's pill below it in the light
        // chrome, the two chrome pieces read as one crowded block when the windows are 60 px apart.
        WindowKind.VIDEO -> floatArrayOf(150f, 200f, 296f, 232f)
        WindowKind.APP -> if (shape == WindowShape.TALL) {
            floatArrayOf(170f, 300f, ChromeTokens.TALL_W, ChromeTokens.TALL_H)
        } else {
            floatArrayOf(288f, 420f, 460f, ChromeTokens.WIDE_H)
        }
    }

    /**
     * Opens an app in a window. The window hosts real content (a page, a clip, or the app itself) and
     * the chrome around it is whatever the scene names, so both readings of the reference run the
     * same code. Opening an app that already has a window brings that window forward instead.
     */
    private fun openWindow(
        kind: WindowKind,
        url: String? = null,
        asset: String? = null,
        appId: String = "",
        title: String = "",
        shape: WindowShape = WindowShape.WIDE
    ) {
        val rect = defaultRect(kind, shape)
        val defaultId = when (kind) {
            WindowKind.WEB -> "browser"
            WindowKind.VIDEO -> "clip"
            WindowKind.APP -> "app"
        }
        val identity = appId.ifEmpty { defaultId }
        val id = "win-$identity"
        val windowTitle = title.ifEmpty {
            when (kind) {
                WindowKind.WEB -> "المتصفح"
                WindowKind.VIDEO -> "فيديو"
                WindowKind.APP -> "تطبيق"
            }
        }
        val desktop = overlay.scene.desktop ?: Desktop()
        // A second window of the same kind would land exactly on the first: step it along instead.
        val shift = 34f * desktop.windows.count { it.kind == kind }
        val window = Window(
            id = id,
            kind = kind,
            title = windowTitle,
            centerX = rect[0] + shift,
            centerY = rect[1] + shift,
            width = rect[2],
            height = rect[3],
            shape = shape,
            appId = identity,
            contentUrl = url,
            tabs = if (kind == WindowKind.WEB) listOf("جوجل", "الأخبار", "فيديو") else emptyList(),
            controlBar = kind == WindowKind.VIDEO
        )
        overlay.scene = overlay.scene.copy(desktop = desktop.open(window), panels = emptyList(), launcher = null)
        Log.i(TAG, "window open $id ${rect[2].toInt()}x${rect[3].toInt()} at ${(rect[0] + shift).toInt()},${(rect[1] + shift).toInt()}")
        logStripGeometry(window)
        if (url != null) panelContent.show(url)
        if (asset != null) startClip(asset, id)
        overlay.post { syncPanelContent() }
    }

    /** Plays a clip inside the window that hosts it, and keeps that window's progress current. */
    private fun startClip(asset: String, windowId: String) {
        videoContent.onProgress = { position, duration, playing ->
            val desktop = overlay.scene.desktop
            val current = desktop?.byId(windowId)
            if (desktop != null && current != null) {
                val progress = if (duration > 0) position.toFloat() / duration else 0f
                val next = current.copy(progress = progress, playing = playing, muted = videoContent.isMuted())
                if (next != current) {
                    overlay.scene = overlay.scene.copy(desktop = desktop.update(windowId) { next })
                }
            }
        }
        videoContent.show(asset)
        overlay.removeCallbacks(progressTick)
        overlay.post(progressTick)
    }

    /** Takes a window off the desktop. The last one closed hands the frame back to the launcher. */
    private fun closeWindow(window: Window) {
        val desktop = overlay.scene.desktop ?: return
        val next = desktop.close(window.id)
        Log.i(TAG, "window close ${window.id} left=${next.windows.size}")
        if (next.isEmpty()) {
            overlay.removeCallbacks(progressTick)
            videoContent.release()
            panelContent.clear()
            overlay.scene = overlay.scene.copy(desktop = next, launcher = Fixtures.launcher.launcher)
        } else {
            overlay.scene = overlay.scene.copy(desktop = next)
        }
        syncPanelContent()
    }

    /**
     * Writes down where the strips drew their controls, so a run taps the numbers the app actually
     * used rather than numbers copied from a comment. A tab that moved is a tap that would have
     * missed, and this is how that cannot happen quietly.
     */
    private fun logStripGeometry(window: Window) {
        val chrome = overlay.scene.chrome
        val slot = chrome.topSlotRect(window)
        if (slot != null) {
            val boxes = WindowStrips.tabs(window, slot)
            val tabs = boxes.joinToString(" ") { "${it.index}:${it.frame.centerX.toInt()},${it.frame.centerY.toInt()}" }
            val plus = WindowStrips.newTabFrame(window, slot)
                ?.let { "${it.centerX.toInt()},${it.centerY.toInt()}" } ?: "none"
            val cross = boxes.firstOrNull { it.selected }
                ?.let { "${(it.frame.right - 9f).toInt()},${it.frame.centerY.toInt()}" } ?: "none"
            Log.i(TAG, "strip ${window.id} tabs $tabs plus $plus cross $cross")
        }
        val bar = chrome.bottomSlotRect(window)
        if (bar != null) {
            val glyphs = WindowStrips.controlGlyphs(window)
            val centers = glyphs.indices.joinToString(" ") { index ->
                val (x, y) = WindowStrips.controlGlyphCenter(bar, index)
                "${x.toInt()},${y.toInt()}"
            }
            val track = WindowStrips.trackFrame(window, bar)
            Log.i(TAG, "control ${window.id} glyphs $centers track ${track.left.toInt()},${track.centerY.toInt()}")
        }
    }

    /** The page each tab of a browser window stands for, in tab order. */
    private val tabPages = HashMap<String, MutableList<String>>()

    /** Pages a browser window's tabs open to when the window is made. */
    private val tabDefaults = listOf(
        "https://www.google.com",
        "https://www.bbc.com/arabic",
        "https://www.youtube.com"
    )

    private fun pagesOf(window: Window): MutableList<String> {
        val existing = tabPages[window.id]
        if (existing != null && existing.size == window.tabs.size) return existing
        val fresh = ArrayList<String>(window.tabs.size)
        window.tabs.indices.forEach { index ->
            fresh.add(
                if (index == 0) window.contentUrl ?: tabDefaults.first()
                else tabDefaults.getOrElse(index) { tabDefaults.first() }
            )
        }
        tabPages[window.id] = fresh
        return fresh
    }

    /**
     * A tap on a tab shows that tab's page. The new-tab control adds one at the end and selects it,
     * so a tap never lands on a tab that does nothing.
     */
    private fun selectTab(window: Window, index: Int) {
        val desktop = overlay.scene.desktop ?: return
        val pages = pagesOf(window)
        if (index == WindowStrips.NEW_TAB_INDEX) {
            val url = tabDefaults.first()
            pages.add(url)
            val next = window.copy(
                tabs = window.tabs + "تبويب ${window.tabs.size + 1}",
                selectedTab = window.tabs.size,
                contentUrl = url
            )
            overlay.scene = overlay.scene.copy(desktop = desktop.update(window.id) { next })
            panelContent.show(url)
            syncPanelContent()
            Log.i(TAG, "tab open total=${next.tabs.size} on ${window.id}")
            logStripGeometry(next)
            return
        }
        val url = pages.getOrNull(index) ?: return
        val next = window.copy(selectedTab = index, contentUrl = url)
        overlay.scene = overlay.scene.copy(desktop = desktop.update(window.id) { next })
        panelContent.show(url)
        syncPanelContent()
        Log.i(TAG, "tab select $index $url on ${window.id}")
        logStripGeometry(next)
    }

    /** The cross on the selected tab closes it; closing the last tab closes the window. */
    private fun closeTab(window: Window, index: Int) {
        val desktop = overlay.scene.desktop ?: return
        if (window.tabs.size <= 1) {
            Log.i(TAG, "tab close last on ${window.id}")
            closeWindow(window)
            return
        }
        if (index !in window.tabs.indices) return
        val pages = pagesOf(window)
        pages.removeAt(index)
        val labels = window.tabs.toMutableList().also { it.removeAt(index) }
        val nextSelected = window.selectedTab.coerceIn(0, labels.size - 1)
        val next = window.copy(tabs = labels, selectedTab = nextSelected, contentUrl = pages[nextSelected])
        overlay.scene = overlay.scene.copy(desktop = desktop.update(window.id) { next })
        panelContent.show(pages[nextSelected])
        syncPanelContent()
        Log.i(TAG, "tab close $index remaining=${labels.size} on ${window.id}")
        logStripGeometry(next)
    }

    /** Runs a glyph from a window's floating pill. */
    /** Brings a minimised window back, wherever the tap came from. */
    private fun restoreWindow(window: Window) {
        val desktop = overlay.scene.desktop ?: return
        Log.i(TAG, "window restore ${window.id}")
        overlay.scene = overlay.scene.copy(desktop = desktop.restore(window.id))
        syncPanelContent()
    }

    private fun handleWindowAction(window: Window, icon: PillIcon) {
        Log.i(TAG, "window action $icon on ${window.id}")
        when (icon) {
            PillIcon.CLOSE -> closeWindow(window)
            PillIcon.BACK -> if (!panelContent.goBack()) closeWindow(window)
            PillIcon.RELOAD -> panelContent.reload()
            PillIcon.PLAY, PillIcon.PAUSE -> videoContent.togglePlay()
            PillIcon.REWIND -> videoContent.seekBy(-10_000)
            PillIcon.FORWARD -> videoContent.seekBy(10_000)
            PillIcon.MUTE, PillIcon.VOLUME -> videoContent.setMuted(!videoContent.isMuted())
            PillIcon.EXPAND, PillIcon.COLLAPSE -> expandWindow(window)
        }
        syncPanelContent()
    }

    /**
     * Where each window sat before it was expanded, so the same glyph puts it back in the place the
     * user left it instead of at the kind's default spot.
     */
    private val rectBeforeExpand = mutableMapOf<String, FloatArray>()

    /** EXPAND fills most of the frame with the window; the same glyph puts it back. */
    private fun expandWindow(window: Window) {
        val desktop = overlay.scene.desktop ?: return
        val wasExpanded = window.width > Spec.REF_W - 60f
        val next = if (wasExpanded) {
            val back = rectBeforeExpand.remove(window.id) ?: defaultRect(window.kind, window.shape)
            window.copy(centerX = back[0], centerY = back[1], width = back[2], height = back[3])
        } else {
            rectBeforeExpand[window.id] =
                floatArrayOf(window.centerX, window.centerY, window.width, window.height)
            // Centred in the room above the taskbar, not in the whole frame: the strip is reserved
            // room, and an expanded window that reached under it would cover the way back to itself.
            window.copy(
                centerX = Spec.REF_W / 2f,
                centerY = Taskbar.strip().top / 2f,
                width = Spec.REF_W - 32f,
                height = Taskbar.strip().top - 220f
            )
        }
        Log.i(TAG, "window ${window.id} wasExpanded=$wasExpanded ${next.width.toInt()}x${next.height.toInt()}")
        overlay.scene = overlay.scene.copy(desktop = desktop.update(window.id) { next })
    }

    private fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(ContextCompat.getMainExecutor(this)) { image ->
                    feedBackdrop(image)
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (error: Exception) {
                // A viewer can block the camera, and some devices have none. Say so and keep drawing.
                Log.w(TAG, "camera unavailable: ${error.message}")
                overlay.drawStandInBackground = true
                showCameraNotice()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /**
     * Says in plain Arabic that the room picture is missing, rather than leaving a black frame that
     * looks like the app failed.
     */
    private fun showCameraNotice() {
        val scene = overlay.scene
        overlay.scene = scene.copy(
            hud = HudState(
                hintLines = listOf("الكاميرا غير متاحة", "سيعمل التطبيق دون صورة للغرفة")
            )
        )
        Log.i(TAG, "camera notice shown")
    }

    /** Downscale the frame and hand it to the blur, then recycle it. Runs off the render path. */
    private fun feedBackdrop(image: ImageProxy) {
        try {
            val bitmap = image.toBitmap()
            backdrop.update(bitmap)
            overlay.invalidate()
        } catch (error: Exception) {
            Log.w(TAG, "backdrop frame skipped: ${error.message}")
        } finally {
            image.close()
        }
    }

    override fun onResume() {
        super.onResume()
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        if (::videoContent.isInitialized) videoContent.resumeAfterBackground()
        if (::panelContent.isInitialized) panelContent.resumeAfterBackground()
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        // A clip or a page that keeps playing after the user leaves the interface is audio he cannot
        // see or stop, on a phone that goes into a pocket. Both are picked up again on the way back.
        if (::videoContent.isInitialized) videoContent.pauseForBackground()
        if (::panelContent.isInitialized) panelContent.pauseForBackground()
    }

    override fun onSensorChanged(event: SensorEvent) {
        // A capture scene fixes its own head angle. The live sensor kept overwriting it a moment after
        // the scene set it, so the turned frame was captured unturned and the turn looked unproven.
        if (sceneName != null) return
        val rotation = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        val orientation = FloatArray(3)
        SensorManager.getOrientation(rotation, orientation)
        val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
        val base = baseAzimuth ?: azimuth.also { baseAzimuth = it }
        var delta = azimuth - base
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        overlay.setYaw(delta)
        syncPanelContent()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /**
     * Back closes what is open before it leaves the app: a panel first, then the environment menu.
     * Without this, back was a one-way door out of a panel.
     */
    @Deprecated("The platform's dispatcher is the modern path, but this keeps back working on 26+")
    override fun onBackPressed() {
        val scene = overlay.scene
        val focusedWindow = scene.desktop?.focused()
        if (focusedWindow != null) {
            Log.i(TAG, "back closes the window")
            closeWindow(focusedWindow)
            return
        }
        if (scene.panels.isNotEmpty()) {
            Log.i(TAG, "back closes the panel")
            closePanel()
            return
        }
        if (scene.envMenu) {
            Log.i(TAG, "back closes the environment menu")
            overlay.scene = scene.copy(envMenu = false)
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        overlay.removeCallbacks(progressTick)
        videoContent.release()
        videoContent.destroy()
        panelContent.destroy()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "InstinctAR"
        private const val VIDEO_ASSET = "media/clip-demo.mp4"
        /** Height of the address band at the top of a browser window's content rectangle. */
        private const val ADDRESS_H = 30f
        /** How far the head is turned in the turned-window capture scene; the app turns one degree at a time. */
        private const val TURN_DEGREES = 10f
        const val EXTRA_SCENE = "scene"
        const val EXTRA_ENV = "env"
        const val EXTRA_URL = "url"
        const val EXTRA_ASSET = "asset"
        const val EXTRA_PKG = "pkg"
    }
}

package ar.instinct.ar

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.StrictMode
import android.os.SystemClock
import android.util.Log
import android.util.Size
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
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import ar.instinct.core.Projection
import ar.instinct.core.Scene
import ar.instinct.core.Spec
import ar.instinct.core.Taskbar
import ar.instinct.core.ChromeTokens
import ar.instinct.core.Window
import ar.instinct.core.WindowKind
import ar.instinct.core.WindowShape
import ar.instinct.core.WindowStrips
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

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

    /** A fixed head turn for a capture, in degrees; null means the real sensor drives it. */
    private var fixedYaw: Float? = null
    private var smoothedYaw = 0f

    private lateinit var apps: AppRepository
    private lateinit var addedApps: AddedApps
    private lateinit var arrangement: ArrangementStore
    private lateinit var videoContent: VideoPanelView
    private var expandedFrom: Panel? = null
    private lateinit var backdrop: BackdropBlur

    /**
     * Camera work runs here, not on the main thread: a frame has to be sampled, blurred and published
     * without competing with the interface that is being drawn over it.
     */
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val cameraFrames = AtomicLong()
    private val cameraDropped = AtomicLong()
    private val analysisMillis = AtomicLong()

    /** Every frame the camera hands us, including the ones the backdrop throttle throws away. */
    private val cameraDelivered = AtomicLong()
    private var statsDelivered = 0L
    private var statsDropped = 0L

    /** Milliseconds between one camera frame and the next, as they arrive at our door. */
    private val cameraIntervalMillis = AtomicLong()
    private var lastCameraAt = 0L
    private var statsIntervalSum = 0L

    /** How long the overlay takes to draw, and how many times it drew, for the camera stats line. */
    private val paintMillis = AtomicLong()
    private val paintCount = AtomicLong()

    /** Set by the capture: how often the backdrop may take a frame, and how big it is. */
    private var backdropIntervalMs = BACKDROP_INTERVAL_MS
    private var lastBackdropAt = 0L
    private var statsFrames = 0L
    private var statsAt = 0L
    private val backdropRepaint = Runnable { overlay.invalidate() }

    /** Whether the interface is on screen, so a trim-memory request can tell a background app from a live one. */
    private var onScreen = false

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
        if (isDebuggable()) installStrictMode()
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
        fixedYaw = intent?.getStringExtra(EXTRA_YAW)?.toFloatOrNull()

        Log.i(TAG, "startup: repositories")
        apps = AppRepository(this)
        addedApps = AddedApps(this)
        arrangement = ArrangementStore(this)

        backdrop = BackdropBlur(
            width = intent?.getIntExtra(EXTRA_BACKDROP, BackdropBlur.WIDTH) ?: BackdropBlur.WIDTH,
            height = intent?.getIntExtra(EXTRA_BACKDROP, BackdropBlur.WIDTH)
                ?.let { it * BackdropBlur.HEIGHT / BackdropBlur.WIDTH } ?: BackdropBlur.HEIGHT
        )
        backdropIntervalMs = intent?.getIntExtra(EXTRA_THROTTLE, BACKDROP_INTERVAL_MS.toInt())?.toLong()
            ?: BACKDROP_INTERVAL_MS
        val root = TouchRoot(this)
        previewView = PreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // A texture view rather than a surface view: the camera image stays inside this window, so
            // the interface draws over it and a capture shows both.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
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
                saveArrangement()
            }
            this.onEnvironmentSelected = { id ->
                // The room slot means the live camera, not a panorama.
                val room = if (id == "room") null else id
                Log.i(TAG, "environment selected $id room=${room ?: "live camera"}")
                this.environment = room
                this.scene = this.scene.copy(envMenu = false)
                syncPanelContent()
                saveArrangement()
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
            // The live app comes back to the workspace it left: the same windows in the same places,
            // in the same room. A capture scene is a known arrangement on purpose and never restores.
            arrangement.loadWindows()?.let { saved ->
                overlay.scene = overlay.scene.copy(desktop = Desktop(saved.windows), launcher = null)
                if (saved.environment != null) overlay.environment = saved.environment
                saved.windows.sortedBy { it.z }.forEach { w ->
                    // The rectangle is logged in the same form a drag end logs it, so a run can compare
                    // the two strings instead of converting one into the other.
                    Log.i(
                        TAG,
                        "window restore ${w.id} ${w.width.toInt()}x${w.height.toInt()} " +
                            "at ${w.centerX.toInt()},${w.centerY.toInt()} " +
                            "rect=window ${w.id} ${w.left.toInt()},${w.top.toInt()}," +
                            "${w.right.toInt()},${w.bottom.toInt()} room=${saved.environment ?: "live camera"}"
                    )
                }
                // A window that comes back has to come back with its page, not as an empty frame.
                saved.windows.firstOrNull { it.contentUrl != null }?.contentUrl?.let { url ->
                    overlay.post { if (::panelContent.isInitialized) panelContent.show(url) }
                }
                Log.i(TAG, "arrangement restored windows=${saved.windows.size}")
            }
            requestCamera()
        }
        Log.i(TAG, "startup: scene=${sceneName ?: "live"} env=${envName ?: "none"}")
        sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
        // A capture can ask for a fixed head turn, so the room and the panels can be compared at a
        // known angle without a sensor. The live app always follows the sensor.
        fixedYaw?.let {
            smoothedYaw = it
            overlay.setYaw(it)
            Log.i(TAG, "fixed yaw $it")
            syncPanelContent()
        }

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
            val url = intent?.getStringExtra(EXTRA_URL) ?: "https://example.com"
            overlay.post { openWindow(WindowKind.WEB, url = url) }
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
            val pageContent = page?.let { chrome.contentRect(it) }
            if (pageContent != null) {
                // The address bar takes a band off the top of the content rectangle and the page
                // gets the rest, which is the order the reference's browser window shows: tabs,
                // address, page.
                val bar = Frame2(
                    pageContent.left + 4f, pageContent.top + 4f,
                    pageContent.right - 4f, pageContent.top + 4f + ADDRESS_H
                )
                placeContent(addressBar, bar, "address bar", 0f, 0f)
                val body = Frame2(pageContent.left, bar.bottom + 2f, pageContent.right, pageContent.bottom)
                // A leaned window's content rectangle is a quad, so the page is placed inside the part
                // of it the projection keeps, and then turned onto the same plane as its frame.
                placeContent(panelContent, page?.let { safeContentRect(it, body) }, "window page", 1f, 1f)
                addressBar.show(page?.contentUrl ?: "", chrome.id == "light-bar")
            } else {
                addressBar.visibility = View.GONE
                placeContent(panelContent, null, "window page", 1f, 1f)
            }
            placeContent(videoContent, clip?.let { safeContentRect(it, chrome.contentRect(it)) }, "window clip", 1f, 1f)
            applyTilt(panelContent, page)
            applyTilt(videoContent, clip)
            logAnchor(painted, page?.let { Frame2(it.left, it.top, it.right, it.bottom) }, pageContent, 1f)
            return
        }
        val panels = painted.panels
        val pagePanel = panels.firstOrNull { it.contentUrl != null }
        val clipPanel = panels.firstOrNull { it.kind == PanelKind.VIDEO }
        placeContent(panelContent, pagePanel?.frame, "panel content", 4f, 14f)
        placeContent(videoContent, clipPanel?.frame, "video content", 4f, 14f)
        logAnchor(painted, pagePanel?.frame, pagePanel?.frame, 4f)
    }

    /**
     * One line per change that says where the frame is on the glass and where its content went, so a
     * run can prove the page turned with the frame instead of staying where the frame used to be.
     */
    private var lastAnchorLine = ""

    private fun logAnchor(scene: Scene, frame: Frame2?, content: Frame2?, inset: Float) {
        if (frame == null || content == null) return
        val line = String.format(
            java.util.Locale.US,
            "anchor yaw=%.1f window=%d,%d,%d,%d content=%d,%d,%d,%d inset=%.0f",
            scene.yawDeg,
            frame.left.toInt(),
            frame.top.toInt(),
            frame.right.toInt(),
            frame.bottom.toInt(),
            content.left.toInt(),
            content.top.toInt(),
            content.right.toInt(),
            content.bottom.toInt(),
            inset
        )
        if (line == lastAnchorLine) return
        lastAnchorLine = line
        Log.i(TAG, line)
    }

    /**
     * The part of a turned window's content area that a flat content view can fill without leaving the
     * frame. The chrome leans; a real view cannot be trusted to lean with it on every device, so it is
     * placed inside the leaning frame rather than allowed to spill past its edge.
     */
    private fun safeContentRect(window: Window, content: Frame2): Frame2 {
        if (window.tiltDeg == 0f) return content
        val quad = Projection.quad(content.left, content.top, content.width, content.height, window.tiltDeg)
        val left = maxOf(quad[0], quad[6]) - content.left
        val right = content.right - minOf(quad[2], quad[4])
        val top = maxOf(quad[1], quad[3]) - content.top
        val bottom = content.bottom - minOf(quad[5], quad[7])
        val l = content.left + left.coerceAtLeast(0f)
        val t = content.top + top.coerceAtLeast(0f)
        val r = content.right - right.coerceAtLeast(0f)
        val b = content.bottom - bottom.coerceAtLeast(0f)
        if (r - l < 40f || b - t < 40f) return content
        return Frame2(l, t, r, b)
    }

    /**
     * Turns a real page or clip onto its window's plane. The chrome is projected through the same angle
     * in the painter, so the page and its frame stay one surface instead of the page lying flat while
     * the frame leans.
     */
    private fun applyTilt(view: View, window: Window?) {
        val scale = if (overlay.width == 0) 1f else overlay.width / Spec.REF_W
        val tilt = window?.tiltDeg ?: 0f
        if (tilt == 0f) {
            view.rotationY = 0f
            view.cameraDistance = 1280f * resources.displayMetrics.density
            return
        }
        // The projection puts the eye Projection.distance() window widths away, so the view's camera
        // has to sit at the same distance in device pixels, or the page leans differently from its frame.
        view.cameraDistance = Projection.distance(window!!.width) * scale
        view.rotationY = -tilt
        Log.i(TAG, "tilt window=${window.id} angle=$tilt cameraDistance=${view.cameraDistance.toInt()}")
        // Read it back a moment later: a transform that is set and then reset draws a flat page, and the
        // only way to tell those apart from a log is to ask the view afterwards.
        view.postDelayed({
            Log.i(
                TAG,
                "tilt readback view=${view.javaClass.simpleName} rotationY=${view.rotationY} " +
                    "rotationX=${view.rotationX} camera=${view.cameraDistance.toInt()} " +
                    "size=${view.width}x${view.height} at ${view.left},${view.top}"
            )
        }, 1200)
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
            // Every window the app opens stands in the room at the reference's angle.
            tiltDeg = Spec.WINDOW_TILT_DEG,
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
        saveArrangement()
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
    /**
     * Writes down where the windows are and which room they stand in. Called after anything that
     * moves, opens or closes one, so a process that is killed without warning still comes back to the
     * workspace the user left.
     */
    private fun saveArrangement() {
        val windows = overlay.scene.desktop?.windows ?: emptyList()
        arrangement.saveWindows(windows, overlay.environment)
        // The model rectangle, in the same form the restore line prints it: the drag-end line is the
        // painted box, which a leaned window widens by the projection, so it cannot be compared to a
        // restored rectangle directly.
        windows.forEach { w ->
            Log.i(
                TAG,
                "arrangement save ${w.id} rect=window ${w.id} ${w.left.toInt()},${w.top.toInt()}," +
                    "${w.right.toInt()},${w.bottom.toInt()} room=${overlay.environment ?: "live camera"}"
            )
        }
    }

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
        saveArrangement()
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

    /**
     * Binds the rear camera to the frame and to the frosted-glass backdrop.
     *
     * The preview is capped at 720p and the analysis stream at 480p: the backdrop is a 96 pixel wide
     * blur, so a bigger frame buys nothing and costs the frame rate. Analysis runs on its own thread,
     * and frames the backdrop cannot use are dropped rather than queued.
     */
    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder()
                    .setResolutionSelector(
                        resolution(PREVIEW_W, PREVIEW_H, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                    )
                    .build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setResolutionSelector(
                        resolution(ANALYSIS_W, ANALYSIS_H, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                    )
                    .build()
                analysis.setAnalyzer(analysisExecutor) { image ->
                    feedBackdrop(image)
                }
                provider.unbindAll()
                // A capture can ask for one stream at a time: two streams on one camera compete for
                // buffers, and the only way to price that is to run each on its own.
                when (intent?.getStringExtra(EXTRA_STREAMS) ?: STREAMS_BOTH) {
                    STREAMS_ANALYSIS -> provider.bindToLifecycle(
                        this, CameraSelector.DEFAULT_BACK_CAMERA, analysis
                    )
                    STREAMS_PREVIEW -> provider.bindToLifecycle(
                        this, CameraSelector.DEFAULT_BACK_CAMERA, preview
                    )
                    else -> provider.bindToLifecycle(
                        this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                    )
                }
                Log.i(
                    TAG,
                    "camera bound preview=${preview.resolutionInfo?.resolution} " +
                        "analysis=${analysis.resolutionInfo?.resolution} " +
                        "streams=${intent?.getStringExtra(EXTRA_STREAMS) ?: STREAMS_BOTH} " +
                        "throttleMs=$backdropIntervalMs " +
                        "backdrop=${backdrop.width}x${backdrop.height}"
                )
                lastBackdropAt = 0L
                lastCameraAt = 0L
                statsFrames = 0L
                statsDelivered = 0L
                statsDropped = 0L
                statsIntervalSum = 0L
                cameraIntervalMillis.set(0)
                cameraDelivered.set(0)
                backdrop.resetTimings()
                paintMillis.set(0)
                paintCount.set(0)
                overlay.paintMillis = paintMillis
                overlay.paintCount = paintCount
                statsAt = SystemClock.uptimeMillis()
                overlay.removeCallbacks(statsTick)
                overlay.postDelayed(statsTick, STATS_INTERVAL_MS)
                // A viewer can hold the camera open and never deliver a frame, which looks exactly like
                // a broken app. If nothing arrives, say so the same way as a refusal.
                overlay.removeCallbacks(cameraWatchdog)
                overlay.postDelayed(cameraWatchdog, CAMERA_WATCHDOG_MS)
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

    /**
     * Feeds one camera frame to the frosted-glass backdrop, on the analysis thread.
     *
     * The pixels are sampled straight out of the camera plane into the small backdrop: no full-size
     * bitmap is allocated per frame, which is what used to make the picture stutter while the
     * interface was being drawn over it.
     */
    private fun feedBackdrop(image: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        // Count every frame the camera hands over, before the throttle decides anything, and the gap
        // since the last one: that gap is the camera's own rate, not ours.
        cameraDelivered.incrementAndGet()
        if (lastCameraAt != 0L) cameraIntervalMillis.addAndGet(now - lastCameraAt)
        lastCameraAt = now
        if (now - lastBackdropAt < backdropIntervalMs) {
            cameraDropped.incrementAndGet()
            image.close()
            return
        }
        lastBackdropAt = now
        val started = SystemClock.uptimeMillis()
        try {
            val plane = image.planes.firstOrNull()
            if (plane != null && image.format == PixelFormat.RGBA_8888) {
                backdrop.updateFromRgba(
                    plane.buffer,
                    image.width,
                    image.height,
                    plane.rowStride,
                    plane.pixelStride
                )
            } else {
                val bitmap = image.toBitmap()
                backdrop.update(bitmap)
                bitmap.recycle()
            }
            cameraFrames.incrementAndGet()
            overlay.post(backdropRepaint)
        } catch (error: Exception) {
            Log.w(TAG, "backdrop frame skipped: ${error.message}")
        } finally {
            analysisMillis.addAndGet(SystemClock.uptimeMillis() - started)
            image.close()
        }
    }

    /** Asks the camera for a size, with a rule for what to do when the sensor does not offer it. */
    private fun resolution(width: Int, height: Int, fallback: Int): ResolutionSelector =
        ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(Size(width, height), fallback))
            .build()

    /**
     * Says out loud what the camera path is doing: how many frames arrived, how fast, how many were
     * dropped and what one cost. Frame rate is otherwise invisible from a screenshot.
     */
    private val statsTick = object : Runnable {
        override fun run() {
            val frames = cameraFrames.get()
            val delivered = cameraDelivered.get()
            val dropped = cameraDropped.get()
            val now = SystemClock.uptimeMillis()
            val elapsed = now - statsAt
            if (elapsed > 0) {
                val fps = (frames - statsFrames) * 1000f / elapsed
                val arrived = (delivered - statsDelivered) * 1000f / elapsed
                val newFrames = frames - statsFrames
                val gaps = delivered - statsDelivered - 1
                val interval = if (gaps > 0) {
                    (cameraIntervalMillis.get() - statsIntervalSum).toFloat() / gaps
                } else 0f
                val perFrame = if (newFrames > 0) analysisMillis.get().toFloat() / frames else 0f
                val draws = paintCount.get()
                val paint = if (draws > 0) paintMillis.get().toFloat() / draws else 0f
                val samples = backdrop.sampleMs.get()
                val blurs = backdrop.blurMs.get()
                val publishes = backdrop.publishMs.get()
                val taken = if (newFrames > 0) newFrames else 1
                Log.i(
                    TAG,
                    String.format(
                        java.util.Locale.US,
                        "camera stats frames=%d fps=%.1f dropped=%d deliveredFps=%.1f gapMs=%.1f " +
                            "analysisMs=%.1f sampleMs=%.1f blurMs=%.1f publishMs=%.1f paintMs=%.1f " +
                            "draws=%d backdrop=%dx%d",
                        frames,
                        fps,
                        dropped,
                        arrived,
                        interval,
                        perFrame,
                        samples.toFloat() / taken,
                        blurs.toFloat() / taken,
                        publishes.toFloat() / taken,
                        paint,
                        draws,
                        backdrop.width,
                        backdrop.height
                    )
                )
                statsFrames = frames
                statsDelivered = delivered
                statsDropped = dropped
                statsIntervalSum = cameraIntervalMillis.get()
                backdrop.resetTimings()
                paintMillis.set(0)
                paintCount.set(0)
                statsAt = now
            }
            overlay.postDelayed(this, STATS_INTERVAL_MS)
        }
    }

    /** Fires once after binding; if the camera never delivered a frame, the notice takes over. */
    private val cameraWatchdog = Runnable {
        if (cameraFrames.get() == 0L) {
            Log.w(TAG, "camera delivered no frames")
            overlay.drawStandInBackground = true
            showCameraNotice()
        }
    }

    override fun onResume() {
        super.onResume()
        onScreen = true
        // A capture that fixes the head turn keeps it: the sensor would pull the room back to the real
        // azimuth within a second and quietly empty the anchoring check of meaning.
        if (fixedYaw != null) return
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        if (::videoContent.isInitialized) videoContent.resumeAfterBackground()
        if (::panelContent.isInitialized) panelContent.resumeAfterBackground()
        // A page dropped under memory pressure comes back rather than leaving an empty panel.
        overlay.scene.panels.firstOrNull { it.contentUrl != null }?.let { panel ->
            if (::panelContent.isInitialized) panel.contentUrl?.let { panelContent.show(it) }
        }
        if (overlay.scene.panels.any { it.kind == PanelKind.VIDEO }) {
            overlay.removeCallbacks(progressTick)
            overlay.post(progressTick)
        }
    }

    override fun onPause() {
        super.onPause()
        onScreen = false
        sensorManager?.unregisterListener(this)
        // A clip or a page that keeps playing after the user leaves the interface is audio he cannot
        // see or stop, on a phone that goes into a pocket. Both are picked up again on the way back.
        if (::videoContent.isInitialized) videoContent.pauseForBackground()
        if (::panelContent.isInitialized) panelContent.pauseForBackground()
        // Nothing keeps drawing or decoding while the app is not on screen.
        overlay.removeCallbacks(progressTick)
    }

    /**
     * The system asking for memory back. Icons, panoramas and the live page are all reloadable, so
     * they are the first things to go rather than letting the process be killed in the background.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            apps.clearIcons()
            overlay.clearCaches()
            backdrop.clear()
            Log.i(TAG, "trim memory $level: caches dropped")
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE && !onScreen) {
            panelContent.trim()
        }
    }

    /** True on a debug build, which is where the strict checks and their log lines are wanted. */
    private fun isDebuggable(): Boolean =
        (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun installStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectLeakedRegistrationObjects()
                .penaltyLog()
                .build()
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        // A capture scene fixes its own head angle. The live sensor kept overwriting it a moment after
        // the scene set it, so the turned frame was captured unturned and the turn looked unproven.
        if (sceneName != null) return
        if (fixedYaw != null) return
        val rotation = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        val orientation = FloatArray(3)
        SensorManager.getOrientation(rotation, orientation)
        val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
        val base = baseAzimuth ?: azimuth.also { baseAzimuth = it }
        var delta = azimuth - base
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        // A hand-held phone's azimuth jitters by about half a degree, and a panel turns about twelve
        // pixels per degree, so the raw value shakes the room. A short low-pass keeps the turn and
        // takes out the shake.
        smoothedYaw += (delta - smoothedYaw) * YAW_SMOOTHING
        overlay.setYaw(smoothedYaw)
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
        overlay.removeCallbacks(statsTick)
        overlay.removeCallbacks(cameraWatchdog)
        analysisExecutor.shutdown()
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
        const val EXTRA_YAW = "yaw"
        /** Camera experiments: backdrop width, backdrop throttle in milliseconds, and which streams. */
        const val EXTRA_BACKDROP = "backdrop"
        const val EXTRA_THROTTLE = "throttle"
        const val EXTRA_STREAMS = "streams"
        const val STREAMS_BOTH = "both"
        const val STREAMS_ANALYSIS = "analysis"
        const val STREAMS_PREVIEW = "preview"

        /** Preview and analysis sizes. The backdrop is 96 pixels wide, so analysis stays small. */
        private const val PREVIEW_W = 1920
        private const val PREVIEW_H = 1080
        private const val ANALYSIS_W = 640
        private const val ANALYSIS_H = 480

        /**
         * How often the backdrop may take a frame: 16 ms, under a 60 fps camera's gap, so a 30 or 60
         * fps stream is followed frame for frame and only a faster one is halved. This was 66 ms,
         * which accepted every second frame of a 28 fps stream and halved the picture to 13 fps for
         * no reason but arithmetic; a frame now costs 5.4 ms at 96x170 (run 49572195351).
         */
        private const val BACKDROP_INTERVAL_MS = 16L
        private const val STATS_INTERVAL_MS = 2000L
        private const val CAMERA_WATCHDOG_MS = 5000L

        /** How much of each new azimuth reading is taken, per sensor event. */
        private const val YAW_SMOOTHING = 0.25f
    }
}

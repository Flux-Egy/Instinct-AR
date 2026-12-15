package ar.instinct.ar

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.StrictMode
import android.util.Log
import android.util.Size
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
import ar.instinct.core.Fixtures
import ar.instinct.core.HudState
import ar.instinct.core.LauncherTile
import ar.instinct.core.Panel
import ar.instinct.core.PanelKind
import ar.instinct.core.PillIcon
import ar.instinct.core.Spec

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
    private var sensorManager: SensorManager? = null
    private var baseAzimuth: Float? = null
    private var sceneName: String? = null
    private var envName: String? = null

    private lateinit var apps: AppRepository
    private lateinit var addedApps: AddedApps
    private lateinit var arrangement: ArrangementStore
    private lateinit var videoContent: VideoPanelView
    private var expandedFrom: Panel? = null
    private val backdrop = BackdropBlur()

    // Reused by every camera frame: one bitmap and one int array for the life of the activity.
    // Turning a frame into a fresh bitmap thirty times a second was the largest source of garbage in
    // the process, and garbage is what a dropped frame is made of.
    private var frameBitmap: android.graphics.Bitmap? = null
    private var framePixels: IntArray? = null
    private var frameRows: ByteArray? = null

    /**
     * Camera frames are turned into a backdrop here, not on the main thread. The main thread was
     * doing that work thirty times a second, between the frames it had to draw.
     */
    private val analysisExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "backdrop").apply { isDaemon = true }
    }

    // Reused by every sensor event, which arrives fifty times a second.
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    /** Whether the activity is on screen, which decides what may be thrown away under memory pressure. */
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
        // Debug builds report main-thread disk work and leaked registrations to logcat, and CI reads
        // those lines and fails the run. A slow call on the main thread is what an ANR is made of, so
        // it is cheaper to catch here than after the user reports a freeze.
        if (isDebuggable()) installStrictMode()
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

        Log.i(TAG, "startup: repositories")
        apps = AppRepository(this)
        addedApps = AddedApps(this)
        arrangement = ArrangementStore(this)

        val root = FrameLayout(this)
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
            // Read the icons the first frame needs before that frame runs, on another thread.
            this@MainActivity.apps.warmIcons(
                this.userTiles.mapNotNull { it.packageName }.take(OverlayView.TILES_PER_PAGE)
            )
            this.onArrangeRequested = { showAppPicker() }
            this.onTileSelected = { tile -> openForTile(tile) }
            this.onOpenPanel = { openWebPanel("https://www.google.com") }
            this.onPanelAction = { panel, icon -> handlePanelAction(panel, icon) }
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
        panelContent = PanelContentView(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            visibility = View.GONE
        }
        videoContent = VideoPanelView(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            visibility = View.GONE
        }
        root.addView(previewView)
        root.addView(overlay)
        // The page sits above the painter so it is visible and scrollable; the panel chrome is inset
        // clear of it, which leaves the handle, the bracket and the pill on the overlay for dragging.
        root.addView(panelContent)
        root.addView(videoContent)
        setContentView(root)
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
            // Capture aid: open a real page in a panel so CI can screenshot live content.
            overlay.scene = Fixtures.launcher
            overlay.post { openWebPanel("https://example.com") }
        }

        if (sceneName == "videopanel") {
            // Capture aid: a panel playing the clip that ships with the app.
            overlay.scene = Fixtures.launcher
            overlay.post { openVideoPanel(VIDEO_ASSET) }
        }

        if (sceneName == "addapps") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { showAppPicker() }
        }
    }

    /** Catalogue tiles that open a real page in a panel. */
    private val webTargets = mapOf(
        "browser" to "https://www.google.com",
        "short" to "https://www.tiktok.com",
        "photos-social" to "https://www.instagram.com",
        "chat" to "https://gemini.google.com"
    )

    private fun openForTile(tile: LauncherTile) {
        if (tile.id == "video") {
            openVideoPanel(VIDEO_ASSET)
            return
        }
        val url = webTargets[tile.id] ?: return
        openWebPanel(url)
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

    /** Keeps the real content view on top of the panel the painter draws, including the yaw shift. */
    private fun syncPanelContent() {
        val panels = overlay.scene.panels
        placeContent(panelContent, panels.firstOrNull { it.contentUrl != null }, "panel content")
        placeContent(videoContent, panels.firstOrNull { it.kind == PanelKind.VIDEO }, "video content")
    }

    /** Puts a real content view exactly over the panel the painter draws for it. */
    private fun placeContent(view: View, panel: Panel?, label: String) {
        if (panel == null || overlay.width == 0) {
            view.visibility = View.GONE
            return
        }
        val scale = overlay.width / Spec.REF_W
        val sideInset = (4f * scale).toInt()
        val bottomInset = (14f * scale).toInt()
        val width = (panel.width * scale).toInt() - sideInset * 2
        val height = (panel.height * scale).toInt() - sideInset - bottomInset
        val left = (panel.left * scale).toInt() + sideInset
        val top = (panel.top * scale).toInt() + sideInset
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
        // Icons for a hundred apps take a moment; warm them on the repository's one background
        // thread. A raw thread per open piled up a thread each time the picker was opened.
        apps.warmIcons(installed.map { it.packageName })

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
                    // The backdrop is blurred into a 96x170 bitmap, so a full-resolution frame is
                    // thrown away the moment it arrives. Asking for a small frame costs the camera
                    // almost nothing and saves copying and allocating several megabytes per frame.
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(320, 568),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                )
                            )
                            .build()
                    )
                    .build()
                analysis.setAnalyzer(analysisExecutor) { image ->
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

    /** Downscale the frame and hand it to the blur. Runs off the render path. */
    private fun feedBackdrop(image: ImageProxy) {
        try {
            val bitmap = frameToBitmap(image) ?: return
            backdrop.update(bitmap)
            // From this thread: postInvalidate is the thread-safe way to ask for a redraw.
            overlay.postInvalidate()
        } catch (error: Exception) {
            Log.w(TAG, "backdrop frame skipped: ${error.message}")
        } finally {
            image.close()
        }
    }

    /**
     * Copies the camera frame into one bitmap that is reused for every frame. `ImageProxy.toBitmap()`
     * allocates a new bitmap per frame; at thirty frames a second that is tens of megabytes a minute
     * handed to the collector, which is what makes a steady camera feed stutter.
     */
    private fun frameToBitmap(image: ImageProxy): android.graphics.Bitmap? {
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        var target = frameBitmap
        if (target == null || target.width != width || target.height != height) {
            target = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            frameBitmap = target
            framePixels = IntArray(width * height)
            frameRows = ByteArray(width * 4)
        }
        val pixels = framePixels ?: IntArray(width * height).also { framePixels = it }
        val rows = frameRows ?: ByteArray(width * 4).also { frameRows = it }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val rowBytes = width * 4
        if (rowBytes > rows.size) return null
        buffer.rewind()
        for (y in 0 until height) {
            val start = y * rowStride
            if (start + rowBytes > buffer.limit()) break
            buffer.position(start)
            buffer.get(rows, 0, rowBytes)
            var source = 0
            var destination = y * width
            while (source + 3 < rowBytes) {
                val red = rows[source].toInt() and 0xFF
                val green = rows[source + 1].toInt() and 0xFF
                val blue = rows[source + 2].toInt() and 0xFF
                val alpha = rows[source + 3].toInt() and 0xFF
                pixels[destination++] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
                source += 4
            }
        }
        target.setPixels(pixels, 0, width, 0, 0, width, height)
        return target
    }

    override fun onResume() {
        super.onResume()
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        onScreen = true
        // The clip and the page resume where they were, and only if they were running.
        videoContent.resumeAfterBackground()
        panelContent.resumePage()
        // A page dropped under memory pressure comes back rather than leaving an empty panel.
        overlay.scene.panels.firstOrNull { it.contentUrl != null }?.let { panel ->
            panel.contentUrl?.let { panelContent.show(it) }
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
        // Nothing keeps drawing, decoding or playing while the app is not on screen: a clip that
        // runs in the background holds the audio focus and keeps the phone warm for nothing.
        videoContent.pauseForBackground()
        panelContent.pausePage()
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
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)
        val azimuth = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
        val base = baseAzimuth ?: azimuth.also { baseAzimuth = it }
        var delta = azimuth - base
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        // Only a real change moves the panel content; the sensor reports fifty times a second even
        // when the phone is still, and re-placing content on every report is work nobody sees.
        if (overlay.setYaw(delta)) syncPanelContent()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /**
     * Back closes what is open before it leaves the app: a panel first, then the environment menu.
     * Without this, back was a one-way door out of a panel.
     */
    @Deprecated("The platform's dispatcher is the modern path, but this keeps back working on 26+")
    override fun onBackPressed() {
        val scene = overlay.scene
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
        apps.shutdown()
        analysisExecutor.shutdownNow()
        backdrop.clear()
        overlay.clearCaches()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "InstinctAR"
        private const val VIDEO_ASSET = "media/clip-demo.mp4"
        const val EXTRA_SCENE = "scene"
        const val EXTRA_ENV = "env"
    }
}

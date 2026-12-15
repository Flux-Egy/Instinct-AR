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
    /** Capture aids: a page, a clip or a package to open, so CI can drive the failure paths too. */
    private var urlArg: String? = null
    private var assetArg: String? = null
    private var packageArg: String? = null

    private lateinit var apps: AppRepository
    private lateinit var addedApps: AddedApps
    private lateinit var arrangement: ArrangementStore
    private lateinit var videoContent: VideoPanelView
    private lateinit var appContent: AppPanelView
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
        appContent = AppPanelView(this).apply {
            layoutParams = FrameLayout.LayoutParams(1, 1)
            visibility = View.GONE
            onOpenFullScreen = { packageName ->
                closePanel()
                apps.open(packageName)
            }
        }
        root.addView(previewView)
        root.addView(overlay)
        // The page sits above the painter so it is visible and scrollable; the panel chrome is inset
        // clear of it, which leaves the handle, the bracket and the pill on the overlay for dragging.
        root.addView(panelContent)
        root.addView(videoContent)
        root.addView(appContent)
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
            // Capture aid: open a real page in a panel so CI can screenshot live content. The URL
            // extra lets CI reach the loading and error states on purpose.
            overlay.scene = Fixtures.launcher
            overlay.post { openWebPanel(urlArg ?: "https://example.com") }
        }

        if (sceneName == "webscroll") {
            // Capture aid: a page taller than its panel, so CI can prove the page scrolls inside the
            // panel and the panel itself does not move.
            overlay.scene = Fixtures.launcher
            overlay.post { openWebPanel("file:///android_asset/pages/scroll.html") }
        }

        if (sceneName == "videopanel") {
            // Capture aid: a panel playing the clip that ships with the app. The asset extra lets
            // CI reach the panel's own failure state on purpose.
            overlay.scene = Fixtures.launcher
            overlay.post { openVideoPanel(assetArg ?: VIDEO_ASSET) }
        }

        if (sceneName == "apppanel") {
            // Capture aid: an installed app inside a panel, so CI can show whether it renders there.
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { openAppPanel(packageArg ?: "com.android.settings") }
        }

        if (sceneName == "addapps") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { showAppPicker() }
        }
    }

    /**
     * Sends a touch that lands on panel chrome straight to the overlay. The web page sits above the
     * painter, so it used to take the whole grip strip and a panel could only be dragged from the few
     * pixels the page did not cover. Everything else goes to the children exactly as before.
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

    /** Catalogue tiles that stand for an app the device may have installed under another name. */
    private val packageTargets = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "gallery" to listOf("com.google.android.apps.photos", "com.android.gallery3d"),
        "assistant" to listOf("com.google.android.googlequicksearchbox"),
        "assistant2" to listOf("com.google.android.googlequicksearchbox")
    )

    /** Catalogue tiles that open a real page in a panel. */
    private val webTargets = mapOf(
        "browser" to "https://www.google.com",
        "short" to "https://www.tiktok.com",
        "photos-social" to "https://www.instagram.com",
        "chat" to "https://gemini.google.com"
    )

    /**
     * Catalogue tiles stand for apps a phone may or may not have. A tile that answered nothing was
     * indistinguishable from a broken app, so every tile now either opens something or says why not.
     */
    private fun openForTile(tile: LauncherTile) {
        if (tile.id == "video") {
            openVideoPanel(VIDEO_ASSET)
            return
        }
        val url = webTargets[tile.id]
        if (url != null) {
            openWebPanel(url)
            return
        }
        val opened = packageTargets[tile.id].orEmpty().firstOrNull { apps.open(it) }
        if (opened != null) {
            Log.i(TAG, "tile ${tile.id} opened $opened")
            return
        }
        Log.i(TAG, "tile ${tile.id} -> no target")
        showNotice(listOf(tile.label, "غير متاح على هذا الجهاز"))
    }

    /** A short Arabic line at the top of the frame; the previous hint comes back on its own. */
    private fun showNotice(lines: List<String>) {
        val previous = overlay.scene.hud
        overlay.scene = overlay.scene.copy(hud = HudState(hintLines = lines))
        overlay.postDelayed({
            if (overlay.scene.hud?.hintLines == lines) {
                overlay.scene = overlay.scene.copy(hud = previous)
            }
        }, 2500)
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
     * Opens an installed app inside a floating panel, where the platform allows it. The app runs on
     * a display of its own and the panel shows that display; if it refuses to render there, the
     * panel says so in Arabic and offers the app on the full screen instead.
     */
    private fun openAppPanel(packageName: String) {
        val saved = if (sceneName == null) arrangement.load() else null
        val panel = Panel(
            id = "app",
            kind = PanelKind.WEB,
            centerX = saved?.centerX ?: (Spec.REF_W / 2f),
            centerY = saved?.centerY ?: 430f,
            width = saved?.width ?: 520f,
            height = saved?.height ?: 330f,
            focused = true,
            curved = true,
            barActive = true,
            title = apps.labelOf(packageName),
            contentPackage = packageName
        )
        // The launcher gives the frame up when a panel opens: tiles must never sit on panel content.
        overlay.scene = overlay.scene.copy(panels = listOf(panel), launcher = null)
        syncPanelContent()
        overlay.post {
            syncPanelContent()
            // The panel rectangle has to be laid out before a display can be sized to it.
            appContent.post { appContent.open(packageName) }
        }
    }

    /** Keeps the real content view on top of the panel the painter draws, including the yaw shift. */
    private fun syncPanelContent() {
        val panels = overlay.scene.panels
        placeContent(panelContent, panels.firstOrNull { it.contentUrl != null }, "panel content")
        placeContent(videoContent, panels.firstOrNull { it.kind == PanelKind.VIDEO }, "video content")
        placeContent(appContent, panels.firstOrNull { it.contentPackage != null }, "app content")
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
        appContent.release()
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
            .setMessage("اضغط مطوّلاً على تطبيق لفتحه داخل لوحة")
            .setView(list)
            .setNegativeButton("إغلاق", null)
            .create()
        // A long press on a row opens that app inside a panel, which is where the platform allows
        // an installed app to be shown without leaving the interface.
        list.setOnItemLongClickListener { _, _, position, _ ->
            val packageName = installed[position].packageName
            Log.i(TAG, "picker open in panel $packageName")
            dialog.dismiss()
            openAppPanel(packageName)
            true
        }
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
        appContent.destroy()
        panelContent.destroy()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "InstinctAR"
        private const val VIDEO_ASSET = "media/clip-demo.mp4"
        const val EXTRA_SCENE = "scene"
        const val EXTRA_ENV = "env"
        const val EXTRA_URL = "url"
        const val EXTRA_ASSET = "asset"
        const val EXTRA_PKG = "pkg"
    }
}

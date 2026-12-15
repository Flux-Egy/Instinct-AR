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
import android.util.Log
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
    private var sensorManager: SensorManager? = null
    private var baseAzimuth: Float? = null
    private var sceneName: String? = null
    private var envName: String? = null

    private lateinit var apps: AppRepository
    private lateinit var addedApps: AddedApps
    private val backdrop = BackdropBlur()

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else Log.w(TAG, "camera permission denied; interface still draws")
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

        Log.i(TAG, "startup: repositories")
        apps = AppRepository(this)
        addedApps = AddedApps(this)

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
            this.userTiles = addedApps.tiles(this@MainActivity.apps)
            this.onArrangeRequested = { showAppPicker() }
        }
        root.addView(previewView)
        root.addView(overlay)
        setContentView(root)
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

        if (sceneName == "addapps") {
            overlay.drawStandInBackground = true
            overlay.scene = Fixtures.launcher
            overlay.post { showAppPicker() }
        }
    }

    /** Lists the apps on the device so the user can put his own into the launcher. */
    private fun showAppPicker() {
        val installed = apps.launchableApps()
        if (installed.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("إضافة تطبيق")
                .setMessage("مفيش تطبيقات ظاهرة على الجهاز.")
                .setPositiveButton("تمام", null)
                .show()
            return
        }
        val labels = installed.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("إضافة تطبيق للقائمة")
            .setItems(labels) { _, index ->
                addedApps.add(installed[index].packageName)
                overlay.userTiles = addedApps.tiles(apps)
            }
            .setNegativeButton("إلغاء", null)
            .show()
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
            }
        }, ContextCompat.getMainExecutor(this))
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
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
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
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val TAG = "InstinctAR"
        const val EXTRA_SCENE = "scene"
        const val EXTRA_ENV = "env"
    }
}

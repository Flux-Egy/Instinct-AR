package ar.instinct.ar

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * An installed app running inside a floating panel.
 *
 * Android has no way to move another app's window into a view. What it does have is a virtual
 * display: the system renders that app onto a display of our own, and the display's surface is what
 * the panel shows. The app keeps running as itself, with its own window, its own back stack and its
 * own permissions; it simply renders somewhere other than the phone's screen.
 *
 * Not every app allows this. An app that is not resizable, or one whose window is marked secure,
 * either refuses to launch on another display or renders nothing. When that happens the panel says
 * so in Arabic and offers to open the app full screen instead of leaving a black rectangle.
 */
class AppPanelView(context: Context) : FrameLayout(context) {

    private val texture = TextureView(context).apply {
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                surface = Surface(st)
                st.setDefaultBufferSize(width.coerceAtLeast(1), height.coerceAtLeast(1))
                // The surface arrives after open() on a fresh view, so the launch happens here when
                // there was nothing to render onto yet.
                packageName?.let { pkg -> if (virtualDisplay == null) launch(pkg, width, height) }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                val w = width.coerceAtLeast(1)
                val h = height.coerceAtLeast(1)
                st.setDefaultBufferSize(w, h)
                virtualDisplay?.resize(w, h, densityDpi())
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                releaseDisplay()
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
    }

    private var virtualDisplay: VirtualDisplay? = null
    private var surface: Surface? = null
    private var packageName: String? = null
    private var running = false
    private var sizeRetries = 0

    private val card: LinearLayout
    private val title: TextView
    private val detail: TextView
    private val openFull: Button

    /** Opens the app on the phone's own screen when it will not render inside the panel. */
    var onOpenFullScreen: ((String) -> Unit)? = null

    init {
        addView(texture)
        setBackgroundColor(0xFF101A20.toInt())

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        title = TextView(context).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        detail = TextView(context).apply {
            textSize = 14f
            setTextColor(0xFFB9C2C8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        openFull = Button(context).apply {
            text = "افتحه على الشاشة"
            textSize = 15f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(dp(200), dp(46)).apply { topMargin = dp(16) }
            setOnClickListener {
                val pkg = packageName ?: return@setOnClickListener
                Log.i(TAG, "app panel open full screen $pkg")
                onOpenFullScreen?.invoke(pkg)
            }
        }
        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable().apply {
                setColor(0xFF101A20.toInt())
                cornerRadius = 12f
            }
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            addView(title)
            addView(detail)
            addView(openFull)
            visibility = View.GONE
        }
        addView(card)
    }

    private fun densityDpi(): Int = resources.displayMetrics.densityDpi

    /** Starts the app on a display of our own and shows that display in the panel. */
    fun open(pkg: String) {
        if (pkg == packageName && running) return
        packageName = pkg
        card.visibility = View.GONE
        visibility = View.VISIBLE
        if (width < 2 || height < 2) {
            // The panel rectangle has not been applied yet. Wait for it, but only for a bounded
            // number of frames: a panel that never gets a size must say so rather than spin.
            if (sizeRetries < 60) {
                sizeRetries++
                post { open(pkg) }
            } else {
                setError("no size")
            }
            return
        }
        sizeRetries = 0
        val st = texture.surfaceTexture
        if (st == null) {
            // No surface yet: onSurfaceTextureAvailable will launch.
            Log.i(TAG, "app panel waiting for surface $pkg")
            return
        }
        if (surface == null) surface = Surface(st)
        launch(pkg, width, height)
    }

    private fun launch(pkg: String, width: Int, height: Int) {
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(pkg)
        } catch (error: Exception) {
            null
        }
        if (intent == null) {
            setError("no launch intent")
            return
        }
        val target = surface ?: run {
            setError("no surface")
            return
        }
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        releaseDisplay()
        val manager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (manager == null) {
            setError("no display manager")
            return
        }
        // A public display is one other apps are allowed to launch onto; a private one only hosts
        // our own activities. Some builds refuse the public flag, so fall back rather than fail.
        val created = try {
            manager.createVirtualDisplay(
                NAME, w, h, densityDpi(), target,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            )
        } catch (error: SecurityException) {
            Log.i(TAG, "app panel public display refused: ${error.javaClass.simpleName}")
            try {
                manager.createVirtualDisplay(NAME, w, h, densityDpi(), target, 0)
            } catch (second: Exception) {
                Log.i(TAG, "app panel display failed: ${second.javaClass.simpleName}")
                null
            }
        } catch (error: Exception) {
            Log.i(TAG, "app panel display failed: ${error.javaClass.simpleName}")
            null
        }
        if (created == null) {
            setError("no display")
            return
        }
        virtualDisplay = created
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            val options = ActivityOptions.makeBasic()
            options.setLaunchDisplayId(created.display.displayId)
            context.startActivity(intent, options.toBundle())
            running = true
            Log.i(TAG, "app panel $pkg display=${created.display.displayId} launched=true")
        } catch (error: Exception) {
            Log.i(TAG, "app panel launch failed ${error.javaClass.simpleName} ${error.message}")
            setError("launch ${error.javaClass.simpleName}")
        }
    }

    private fun setError(reason: String) {
        running = false
        title.text = "التطبيق لا يظهر داخل اللوحة"
        detail.text = "يمكنك فتحه على الشاشة كاملة"
        card.bringToFront()
        card.visibility = View.VISIBLE
        Log.i(TAG, "app panel state error ${packageName ?: ""} $reason")
    }

    private fun releaseDisplay() {
        virtualDisplay?.release()
        virtualDisplay = null
        running = false
    }

    fun release() {
        releaseDisplay()
        visibility = View.GONE
    }

    fun destroy() {
        releaseDisplay()
        surface?.release()
        surface = null
    }

    private companion object {
        const val TAG = "InstinctAppPanel"
        const val NAME = "instinct-app"
    }
}

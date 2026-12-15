package ar.instinct.ar

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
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
import java.io.File

/**
 * Real video inside a floating panel. The clip ships with the app as an original asset, so a panel
 * that promises video shows video rather than a painted placeholder.
 *
 * When the clip cannot be played, the panel says so in Arabic instead of showing a dark rectangle
 * that looks like a broken panel, and offers to try again.
 */
class VideoPanelView(context: Context) : FrameLayout(context) {

    private val texture = TextureView(context).apply {
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                surface = Surface(st)
                player?.setSurface(surface)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                player?.setSurface(null)
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
    }

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var assetName: String? = null
    private var muted = false
    private var prepared = false
    private var failed = false
    private var resumeOnReturn = false

    private val card: LinearLayout
    private val title: TextView
    private val detail: TextView
    private val retry: Button

    /** Reports position, duration and whether the clip is running, for the media bar. */
    var onProgress: ((positionMs: Int, durationMs: Int, playing: Boolean) -> Unit)? = null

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
        retry = Button(context).apply {
            text = "إعادة المحاولة"
            textSize = 15f
            isAllCaps = false
            setTextColor(0xFF141416.toInt())
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(23).toFloat()
            }
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(dp(190), dp(46)).apply { topMargin = dp(16) }
            setOnClickListener {
                Log.i(TAG, "video retry tap")
                assetName?.let { show(it, force = true) }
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
            addView(retry)
            visibility = View.GONE
        }
        addView(card)
    }

    fun show(asset: String, force: Boolean = false) {
        if (!force && assetName == asset && player != null) return
        release()
        assetName = asset
        failed = false
        card.visibility = View.GONE
        val mp = MediaPlayer()
        player = mp
        try {
            setSource(mp, asset)
            mp.isLooping = true
            mp.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
            mp.setOnPreparedListener {
                Log.i(TAG, "video prepared $asset duration=${it.duration}")
                surface?.let { s -> it.setSurface(s) }
                it.start()
                prepared = true
                card.visibility = View.GONE
                Log.i(TAG, "video state ready $asset")
                onProgress?.invoke(0, it.duration, true)
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.i(TAG, "video error $what $extra")
                setError("what=$what extra=$extra")
                true
            }
            mp.prepareAsync()
            visibility = VISIBLE
        } catch (error: Exception) {
            Log.i(TAG, "video failed ${error.javaClass.simpleName}")
            release()
            setError("${error.javaClass.simpleName}")
        }
    }

    /**
     * Points the player at the clip in the APK. The build stores it uncompressed, so it can be read
     * where it is; copying it into the cache first was a disk write on the main thread on the frame
     * the panel opened. The copy stays as a fallback for a build where the asset is compressed.
     */
    private fun setSource(mp: MediaPlayer, asset: String) {
        val descriptor = try {
            context.assets.openFd(asset)
        } catch (error: Exception) {
            null
        }
        if (descriptor != null) {
            descriptor.use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            return
        }
        val file = copyAsset(asset) ?: throw java.io.IOException("asset missing $asset")
        mp.setDataSource(file.absolutePath)
    }

    /** Says in Arabic that the clip did not play, and keeps a way to try again. */
    private fun setError(reason: String) {
        failed = true
        prepared = false
        title.text = "تعذّر تشغيل الفيديو"
        detail.text = "الملف غير موجود أو لا يمكن تشغيله"
        card.bringToFront()
        card.visibility = View.VISIBLE
        visibility = View.VISIBLE
        onProgress?.invoke(0, 0, false)
        Log.i(TAG, "video state error ${assetName ?: ""} $reason")
    }

    private fun copyAsset(asset: String): File? {
        val out = File(context.cacheDir, asset.replace('/', '-'))
        if (out.exists() && out.length() > 0) return out
        return try {
            context.assets.open(asset).use { input -> out.outputStream().use { input.copyTo(it) } }
            out
        } catch (error: Exception) {
            Log.i(TAG, "asset copy failed ${error.javaClass.simpleName}")
            null
        }
    }

    /** True when the clip is running. */
    fun isPlaying(): Boolean =
        prepared && player?.let { runCatching { it.isPlaying }.getOrDefault(false) } == true

    fun positionMs(): Int = if (prepared) runCatching { player?.currentPosition ?: 0 }.getOrDefault(0) else 0

    fun durationMs(): Int = if (prepared) runCatching { player?.duration ?: 0 }.getOrDefault(0) else 0

    fun togglePlay() {
        if (!prepared) return
        val mp = player ?: return
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                Log.i(TAG, "video pause at ${positionMs()}")
            } else {
                mp.start()
                Log.i(TAG, "video play at ${positionMs()}")
            }
        }
        publish()
    }

    fun seekBy(deltaMs: Int) {
        if (!prepared) return
        val mp = player ?: return
        val from = runCatching { mp.currentPosition }.getOrDefault(0)
        val duration = runCatching { mp.duration }.getOrDefault(0)
        val target = (from + deltaMs).coerceIn(0, duration)
        runCatching { mp.seekTo(target) }
        Log.i(TAG, "video seek $from->$target of $duration playing=${isPlaying()}")
        publish()
    }

    /** Jumps to a fraction of the clip, for dragging the media bar. */
    fun seekToFraction(fraction: Float) {
        if (!prepared) return
        val mp = player ?: return
        val duration = runCatching { mp.duration }.getOrDefault(0)
        if (duration <= 0) return
        val from = runCatching { mp.currentPosition }.getOrDefault(0)
        val target = (duration * fraction.coerceIn(0f, 1f)).toInt()
        runCatching { mp.seekTo(target) }
        Log.i(TAG, "video seek $from->$target of $duration from=bar")
        publish()
    }

    fun setMuted(value: Boolean) {
        muted = value
        val volume = if (muted) 0f else 1f
        player?.let { runCatching { it.setVolume(volume, volume) } }
        Log.i(TAG, "video mute ${if (muted) "on" else "off"} volume=$volume")
        publish()
    }

    fun isMuted(): Boolean = muted

    /**
     * Stops the clip when the interface leaves the screen. A phone goes into a pocket with the app
     * still running, and a clip that keeps playing there is audio the user cannot stop or see.
     */
    fun pauseForBackground() {
        if (!prepared) return
        val mp = player ?: return
        val wasPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
        resumeOnReturn = wasPlaying
        if (wasPlaying) {
            runCatching { mp.pause() }
            Log.i(TAG, "video pause at ${positionMs()} reason=background")
        }
        publish()
    }

    /** Picks the clip back up only if it was running when the interface left the screen. */
    fun resumeAfterBackground() {
        if (!prepared || !resumeOnReturn) return
        resumeOnReturn = false
        runCatching { player?.start() }
        Log.i(TAG, "video play at ${positionMs()} reason=background")
        publish()
    }

    /** Called on a timer by the activity so the media bar follows the clip. */
    fun publish() {
        // Asking a player for its duration or position before it is prepared is an error state, and
        // the timer starts the moment the panel opens, so this guard is load bearing.
        if (!prepared) return
        val mp = player ?: return
        val position = runCatching { mp.currentPosition }.getOrDefault(0)
        val duration = runCatching { mp.duration }.getOrDefault(0)
        onProgress?.invoke(position, duration, isPlaying())
    }

    fun release() {
        player?.let { mp ->
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
        player = null
        prepared = false
        resumeOnReturn = false
        onProgress?.invoke(0, 0, false)
    }

    fun destroy() {
        release()
    }

    private companion object {
        const val TAG = "InstinctVideo"
    }
}

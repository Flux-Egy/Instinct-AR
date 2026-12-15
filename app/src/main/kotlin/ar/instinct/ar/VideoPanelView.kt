package ar.instinct.ar

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File

/**
 * Real video inside a floating panel. The clip ships with the app as an original asset, so a panel
 * that promises video shows video rather than a painted placeholder.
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
    private var resumedOnReturn = false

    /** Reports position, duration and whether the clip is running, for the media bar. */
    var onProgress: ((positionMs: Int, durationMs: Int, playing: Boolean) -> Unit)? = null

    init {
        addView(texture)
        setBackgroundColor(0xFF101A20.toInt())
    }

    fun show(asset: String) {
        if (assetName == asset && player != null) return
        release()
        assetName = asset
        val mp = MediaPlayer()
        player = mp
        try {
            setSource(mp, asset)
            mp.isLooping = true
            mp.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
            mp.setOnPreparedListener {
                Log.i(TAG, "video prepared $asset")
                surface?.let { s -> it.setSurface(s) }
                it.start()
                prepared = true
                onProgress?.invoke(0, it.duration, true)
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.i(TAG, "video error $what $extra")
                true
            }
            mp.prepareAsync()
            visibility = VISIBLE
        } catch (error: Exception) {
            Log.i(TAG, "video failed ${error.javaClass.simpleName}")
            release()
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

    /** Stops the clip while the app is not on screen, remembering whether it was running. */
    fun pauseForBackground() {
        val mp = player ?: return
        resumedOnReturn = prepared && runCatching { mp.isPlaying }.getOrDefault(false)
        if (resumedOnReturn) {
            runCatching { mp.pause() }
            Log.i(TAG, "video paused for background")
        }
    }

    /** Starts the clip again only if it was running when the app went to the background. */
    fun resumeAfterBackground() {
        if (!resumedOnReturn) return
        resumedOnReturn = false
        val mp = player ?: return
        if (prepared) {
            runCatching { mp.start() }
            Log.i(TAG, "video resumed after background")
        }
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

    fun togglePlay() {
        if (!prepared) return
        val mp = player ?: return
        runCatching {
            if (mp.isPlaying) mp.pause() else mp.start()
        }
        publish()
    }

    fun seekBy(deltaMs: Int) {
        if (!prepared) return
        val mp = player ?: return
        val target = (runCatching { mp.currentPosition }.getOrDefault(0) + deltaMs)
            .coerceIn(0, runCatching { mp.duration }.getOrDefault(0))
        runCatching { mp.seekTo(target) }
        publish()
    }

    /** Jumps to a fraction of the clip, for dragging the media bar. */
    fun seekToFraction(fraction: Float) {
        if (!prepared) return
        val mp = player ?: return
        val duration = runCatching { mp.duration }.getOrDefault(0)
        if (duration <= 0) return
        runCatching { mp.seekTo((duration * fraction.coerceIn(0f, 1f)).toInt()) }
        publish()
    }

    fun setMuted(value: Boolean) {
        muted = value
        val volume = if (muted) 0f else 1f
        player?.let { runCatching { it.setVolume(volume, volume) } }
    }

    fun isMuted(): Boolean = muted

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
        resumedOnReturn = false
        onProgress?.invoke(0, 0, false)
    }

    fun destroy() {
        release()
    }

    private companion object {
        const val TAG = "InstinctVideo"
    }
}

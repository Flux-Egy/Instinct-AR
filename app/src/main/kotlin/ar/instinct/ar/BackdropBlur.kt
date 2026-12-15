package ar.instinct.ar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import ar.instinct.core.BoxBlur
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * Keeps a small, blurred copy of what is behind the interface so frosted glass has something real to
 * show. It works on a tiny bitmap, which costs a fraction of a full-frame blur, and the canvas scales
 * it back up with filtering. That is the lightweight fallback: no full-resolution blur, no extra
 * render pass over the camera texture.
 *
 * The size is a choice, not a constant: the camera path asks for the smallest backdrop that still
 * reads as a picture of the room, and a capture can ask for a different size to price the work.
 *
 * Two bitmaps are kept and swapped instead of a new one being allocated per frame, so a live camera
 * does not leave 65 KB of garbage behind it thirty times a second.
 */
class BackdropBlur(val width: Int = WIDTH, val height: Int = HEIGHT) {

    @Volatile
    var bitmap: Bitmap? = null
        private set

    private var pixels = IntArray(width * height)
    private val scratch = IntArray(width * height)

    /** Where the time goes, in milliseconds, since the last reset. Read by the camera stats line. */
    val sampleMs = AtomicLong(0)
    val blurMs = AtomicLong(0)
    val publishMs = AtomicLong(0)

    private var front = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private var back = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    /**
     * One downscale target, drawn into and reused. Scaling into a fresh bitmap each frame left a
     * 65 KB bitmap behind every frame the camera fed, which is garbage the collector chases while the
     * interface draws.
     */
    private val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val smallCanvas = Canvas(small)
    private val scalePaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = true
        isDither = true
    }
    private val sourceRect = Rect()
    private val targetRect = RectF(0f, 0f, width.toFloat(), height.toFloat())

    fun resetTimings() {
        sampleMs.set(0)
        blurMs.set(0)
        publishMs.set(0)
    }

    /** Feed a camera frame or any background bitmap; safe to call from a background thread. */
    fun update(source: Bitmap) {
        if (source.width <= 0 || source.height <= 0) return
        if (source.isRecycled) return
        val started = android.os.SystemClock.uptimeMillis()
        sourceRect.set(0, 0, source.width, source.height)
        smallCanvas.drawBitmap(source, sourceRect, targetRect, scalePaint)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        sampleMs.addAndGet(android.os.SystemClock.uptimeMillis() - started)
        finish()
    }

    /**
     * Samples a camera's RGBA_8888 plane straight into the small backdrop. This is the path the live
     * camera takes: it never allocates a full-size bitmap, so a frame costs a sample and a blur
     * instead of a conversion, a copy and a garbage collection.
     */
    fun updateFromRgba(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int) {
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride < 3) return
        val started = android.os.SystemClock.uptimeMillis()
        val src = buffer.duplicate()
        val limit = src.limit()
        for (y in 0 until this.height) {
            val sy = (y * height / this.height).coerceIn(0, height - 1)
            val rowStart = sy * rowStride
            val out = y * this.width
            for (x in 0 until this.width) {
                val sx = (x * width / this.width).coerceIn(0, width - 1)
                val i = rowStart + sx * pixelStride
                if (i + 2 < limit) {
                    val r = src.get(i).toInt() and 0xFF
                    val g = src.get(i + 1).toInt() and 0xFF
                    val b = src.get(i + 2).toInt() and 0xFF
                    pixels[out + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        sampleMs.addAndGet(android.os.SystemClock.uptimeMillis() - started)
        finish()
    }

    /** Drops the backdrop so a trim-memory request can reclaim it; the next frame fills it again. */
    @Synchronized
    fun clear() {
        bitmap = null
    }

    /** Blurs the sampled pixels and publishes them for the next draw. */
    private fun finish() {
        val blurStart = android.os.SystemClock.uptimeMillis()
        BoxBlur.blur(pixels, width, height, RADIUS, PASSES, scratch)
        blurMs.addAndGet(android.os.SystemClock.uptimeMillis() - blurStart)
        val publishStart = android.os.SystemClock.uptimeMillis()
        back.setPixels(pixels, 0, width, 0, 0, width, height)
        // Publish the filled bitmap and take the one the canvas is done with, so no frame allocates.
        val next = front
        front = back
        back = next
        bitmap = front
        publishMs.addAndGet(android.os.SystemClock.uptimeMillis() - publishStart)
    }

    companion object {
        const val WIDTH = 96
        const val HEIGHT = 170
        private const val RADIUS = 4
        private const val PASSES = 2
    }
}

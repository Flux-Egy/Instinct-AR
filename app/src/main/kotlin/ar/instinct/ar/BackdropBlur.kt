package ar.instinct.ar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

/**
 * Keeps a small, blurred copy of what is behind the interface so frosted glass has something real to
 * show. It works on a 96x170 bitmap, which costs a fraction of a full-frame blur, and the canvas
 * scales it back up with filtering. That is the lightweight fallback: no full-resolution blur, no
 * extra render pass over the camera texture.
 *
 * Everything here is allocated once. The camera path calls [update] up to thirty times a second, so a
 * bitmap, an int array or a blur buffer created per frame is garbage the collector has to chase while
 * the interface is drawing. Two output bitmaps are kept and swapped, so the frame being drawn is
 * never the one being written.
 */
class BackdropBlur {

    @Volatile
    var bitmap: Bitmap? = null
        private set

    private val pixels = IntArray(WIDTH * HEIGHT)
    private val scratch = IntArray(WIDTH * HEIGHT)

    /** Two outputs, swapped each update: the render thread reads one while the other is written. */
    private val outputs = arrayOf(
        Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888),
        Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    )
    private var nextOutput = 0

    /** One downscale target, reused: drawing into it is cheaper than scaling a bitmap per frame. */
    private val small = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    private val smallCanvas = Canvas(small)
    private val scalePaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = true
        isDither = true
    }
    private val sourceRect = Rect()
    private val targetRect = RectF(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat())

    /** Feed a camera frame or any background bitmap; safe to call from a background thread. */
    @Synchronized
    fun update(source: Bitmap) {
        if (source.width <= 0 || source.height <= 0) return
        if (source.isRecycled) return
        sourceRect.set(0, 0, source.width, source.height)
        smallCanvas.drawBitmap(source, sourceRect, targetRect, scalePaint)
        small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        boxBlur(pixels, scratch, WIDTH, HEIGHT, RADIUS, PASSES)
        val target = outputs[nextOutput]
        nextOutput = 1 - nextOutput
        target.setPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        bitmap = target
    }

    /** Drops the backdrop so a trim-memory request can reclaim it; the next frame fills it again. */
    @Synchronized
    fun clear() {
        bitmap = null
    }

    /**
     * Box blur with a running sum: each pixel costs the same no matter how wide the radius is, where
     * summing the window per pixel cost (2 * radius + 1) adds. Edges are clamped, which is what the
     * per-pixel version did, so the picture is unchanged.
     */
    private fun boxBlur(data: IntArray, temp: IntArray, width: Int, height: Int, radius: Int, passes: Int) {
        val window = radius * 2 + 1
        repeat(passes) {
            // Horizontal: data -> temp.
            for (y in 0 until height) {
                val row = y * width
                var r = 0
                var g = 0
                var b = 0
                for (dx in -radius..radius) {
                    val c = data[row + dx.coerceIn(0, width - 1)]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                }
                for (x in 0 until width) {
                    temp[row + x] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                    val leaving = data[row + (x - radius).coerceIn(0, width - 1)]
                    val entering = data[row + (x + radius + 1).coerceIn(0, width - 1)]
                    r += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
                    g += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
                    b += (entering and 0xFF) - (leaving and 0xFF)
                }
            }
            // Vertical: temp -> data.
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in -radius..radius) {
                    val c = temp[dy.coerceIn(0, height - 1) * width + x]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                }
                for (y in 0 until height) {
                    data[y * width + x] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                    val leaving = temp[(y - radius).coerceIn(0, height - 1) * width + x]
                    val entering = temp[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                    r += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
                    g += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
                    b += (entering and 0xFF) - (leaving and 0xFF)
                }
            }
        }
    }

    companion object {
        private const val WIDTH = 96
        private const val HEIGHT = 170
        private const val RADIUS = 4
        private const val PASSES = 2
    }
}

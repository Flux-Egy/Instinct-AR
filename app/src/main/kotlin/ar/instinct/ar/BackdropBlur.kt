package ar.instinct.ar

import android.graphics.Bitmap
import java.nio.ByteBuffer

/**
 * Keeps a small, blurred copy of what is behind the interface so frosted glass has something real to
 * show. It works on a 96x170 bitmap, which costs a fraction of a full-frame blur, and the canvas
 * scales it back up with filtering. That is the lightweight fallback: no full-resolution blur, no
 * extra render pass over the camera texture.
 */
class BackdropBlur {

    @Volatile
    var bitmap: Bitmap? = null
        private set

    private var pixels = IntArray(WIDTH * HEIGHT)

    /** Feed a camera frame or any background bitmap; safe to call from a background thread. */
    fun update(source: Bitmap) {
        if (source.width <= 0 || source.height <= 0) return
        val small = Bitmap.createScaledBitmap(source, WIDTH, HEIGHT, true)
        small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        if (small !== source) small.recycle()
        finish()
    }

    /**
     * Samples a camera's RGBA_8888 plane straight into the small backdrop. This is the path the live
     * camera takes: it never allocates a full-size bitmap, so a frame costs a sample and a blur
     * instead of a conversion, a copy and a garbage collection.
     */
    fun updateFromRgba(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int) {
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride < 3) return
        val src = buffer.duplicate()
        val limit = src.limit()
        for (y in 0 until HEIGHT) {
            val sy = (y * height / HEIGHT).coerceIn(0, height - 1)
            val rowStart = sy * rowStride
            val out = y * WIDTH
            for (x in 0 until WIDTH) {
                val sx = (x * width / WIDTH).coerceIn(0, width - 1)
                val i = rowStart + sx * pixelStride
                if (i + 2 < limit) {
                    val r = src.get(i).toInt() and 0xFF
                    val g = src.get(i + 1).toInt() and 0xFF
                    val b = src.get(i + 2).toInt() and 0xFF
                    pixels[out + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        finish()
    }

    /** Blurs the sampled pixels and publishes them for the next draw. */
    private fun finish() {
        boxBlur(pixels, WIDTH, HEIGHT, RADIUS, PASSES)
        val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        val previous = bitmap
        bitmap = out
        previous?.recycle()
    }

    private fun boxBlur(data: IntArray, width: Int, height: Int, radius: Int, passes: Int) {
        val temp = IntArray(data.size)
        repeat(passes) {
            // horizontal
            for (y in 0 until height) {
                val row = y * width
                for (x in 0 until width) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var count = 0
                    for (dx in -radius..radius) {
                        val xx = (x + dx).coerceIn(0, width - 1)
                        val c = data[row + xx]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    temp[row + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
            // vertical
            for (x in 0 until width) {
                for (y in 0 until height) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var count = 0
                    for (dy in -radius..radius) {
                        val yy = (y + dy).coerceIn(0, height - 1)
                        val c = temp[yy * width + x]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    data[y * width + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
        }
    }

    companion object {
        const val WIDTH = 96
        const val HEIGHT = 170
        private const val RADIUS = 4
        private const val PASSES = 2
    }
}

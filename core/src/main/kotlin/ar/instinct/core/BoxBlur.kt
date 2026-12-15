package ar.instinct.core

/**
 * The blur behind frosted glass, over an ARGB pixel buffer.
 *
 * A box blur with a running sum: each pixel's window is one add and one subtract away from its
 * neighbour's, so the work is a handful of operations per pixel instead of one per tap. The result is
 * identical to summing every tap for every pixel, edges included, because a window that runs off the
 * edge counts the edge pixel again, exactly as the plain version's clamped index does.
 *
 * [scratch] must be the same size as [pixels]; it is passed in so a live camera does not allocate a
 * buffer per frame.
 */
object BoxBlur {

    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int, scratch: IntArray) {
        require(pixels.size >= width * height) { "buffer smaller than $width x $height" }
        require(scratch.size >= width * height) { "scratch smaller than $width x $height" }
        val window = 2 * radius + 1
        val longest = maxOf(width, height)
        val pr = IntArray(longest + 1)
        val pg = IntArray(longest + 1)
        val pb = IntArray(longest + 1)
        repeat(passes) {
            horizontal(pixels, scratch, width, height, radius, window, pr, pg, pb)
            vertical(scratch, pixels, width, height, radius, window, pr, pg, pb)
        }
    }

    /** Sums each pixel's window across a row, writing into [out]. */
    private fun horizontal(
        data: IntArray,
        out: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        window: Int,
        pr: IntArray,
        pg: IntArray,
        pb: IntArray
    ) {
        for (y in 0 until height) {
            val row = y * width
            pr[0] = 0
            pg[0] = 0
            pb[0] = 0
            for (x in 0 until width) {
                val c = data[row + x]
                pr[x + 1] = pr[x] + ((c shr 16) and 0xFF)
                pg[x + 1] = pg[x] + ((c shr 8) and 0xFF)
                pb[x + 1] = pb[x] + (c and 0xFF)
            }
            val first = data[row]
            val last = data[row + width - 1]
            for (x in 0 until width) {
                val lo = x - radius
                val hi = x + radius
                val below = if (lo < 0) -lo else 0
                val above = if (hi > width - 1) hi - (width - 1) else 0
                val a = if (lo < 0) 0 else lo
                val b = if (hi > width - 1) width - 1 else hi
                val r = (pr[b + 1] - pr[a]) + ((first shr 16) and 0xFF) * below + ((last shr 16) and 0xFF) * above
                val g = (pg[b + 1] - pg[a]) + ((first shr 8) and 0xFF) * below + ((last shr 8) and 0xFF) * above
                val bl = (pb[b + 1] - pb[a]) + (first and 0xFF) * below + (last and 0xFF) * above
                out[row + x] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (bl / window)
            }
        }
    }

    /** Sums each pixel's window down a column, writing back into [data]. */
    private fun vertical(
        data: IntArray,
        out: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        window: Int,
        pr: IntArray,
        pg: IntArray,
        pb: IntArray
    ) {
        for (x in 0 until width) {
            pr[0] = 0
            pg[0] = 0
            pb[0] = 0
            for (y in 0 until height) {
                val c = data[y * width + x]
                pr[y + 1] = pr[y] + ((c shr 16) and 0xFF)
                pg[y + 1] = pg[y] + ((c shr 8) and 0xFF)
                pb[y + 1] = pb[y] + (c and 0xFF)
            }
            val first = data[x]
            val last = data[(height - 1) * width + x]
            for (y in 0 until height) {
                val lo = y - radius
                val hi = y + radius
                val below = if (lo < 0) -lo else 0
                val above = if (hi > height - 1) hi - (height - 1) else 0
                val a = if (lo < 0) 0 else lo
                val b = if (hi > height - 1) height - 1 else hi
                val r = (pr[b + 1] - pr[a]) + ((first shr 16) and 0xFF) * below + ((last shr 16) and 0xFF) * above
                val g = (pg[b + 1] - pg[a]) + ((first shr 8) and 0xFF) * below + ((last shr 8) and 0xFF) * above
                val bl = (pb[b + 1] - pb[a]) + (first and 0xFF) * below + (last and 0xFF) * above
                out[y * width + x] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (bl / window)
            }
        }
    }
}

package ar.instinct.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The running-sum blur has to give the same picture as summing every tap, including at the edges where
 * the plain version's index is clamped. A cheaper blur that looks the same is not the claim; the same
 * pixels are.
 */
class BoxBlurTest {

    /** The plain version, kept here as the thing to agree with: one sum per tap, clamped at the edges. */
    private fun plain(data: IntArray, width: Int, height: Int, radius: Int, passes: Int) {
        val temp = IntArray(data.size)
        repeat(passes) {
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

    private fun randomPixels(width: Int, height: Int, seed: Int): IntArray {
        val random = Random(seed)
        return IntArray(width * height) {
            (0xFF shl 24) or (random.nextInt(256) shl 16) or (random.nextInt(256) shl 8) or random.nextInt(256)
        }
    }

    @Test
    fun `matches the plain blur on random pixels`() {
        for (seed in 1..8) {
            val width = 96
            val height = 170
            val mine = randomPixels(width, height, seed)
            val theirs = mine.copyOf()
            BoxBlur.blur(mine, width, height, radius = 4, passes = 2, scratch = IntArray(mine.size))
            plain(theirs, width, height, radius = 4, passes = 2)
            for (i in mine.indices) {
                assertEquals(
                    theirs[i].toUInt(),
                    mine[i].toUInt(),
                    "pixel $i of ${width}x$height differs on seed $seed"
                )
            }
        }
    }

    @Test
    fun `matches the plain blur at the smallest size and a wide radius`() {
        val width = 3
        val height = 2
        val mine = randomPixels(width, height, 99)
        val theirs = mine.copyOf()
        BoxBlur.blur(mine, width, height, radius = 4, passes = 2, scratch = IntArray(mine.size))
        plain(theirs, width, height, radius = 4, passes = 2)
        assertEquals(theirs.toList(), mine.toList())
    }

    @Test
    fun `a flat field stays flat`() {
        val width = 48
        val height = 85
        val flat = IntArray(width * height) { 0xFF336699.toInt() }
        BoxBlur.blur(flat, width, height, radius = 4, passes = 2, scratch = IntArray(flat.size))
        for (pixel in flat) assertEquals(0xFF336699.toInt(), pixel)
    }

    @Test
    fun `the backdrop size the camera uses is still the one that is blurred`() {
        // 96x170 and 48x85 are the sizes the camera scenes ask for; both have to work.
        for ((width, height) in listOf(96 to 170, 48 to 85)) {
            val mine = randomPixels(width, height, width)
            val theirs = mine.copyOf()
            BoxBlur.blur(mine, width, height, radius = 4, passes = 2, scratch = IntArray(mine.size))
            plain(theirs, width, height, radius = 4, passes = 2)
            assertEquals(theirs.toList(), mine.toList(), "differs at ${width}x$height")
        }
    }
}

package ar.instinct.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where a flat window lands on the glass when it stands in the room at an angle.
 *
 * The reference clips show windows turned a few degrees away from the viewer, and that turn is what
 * makes them read as objects standing in the room instead of pictures pasted on the screen. A window
 * is turned about a vertical axis through its own centre and seen from [DISTANCE_RATIO] window widths
 * away. One homography covers the whole effect; [toWindow] is its inverse, and that is the direction a
 * tap has to travel so a finger lands on what it sees.
 *
 * Window space is the flat rectangle: (0,0) at its top-left corner and (width, height) at its
 * bottom-right. Screen space is the reference frame (576 x 1024) after the room has already turned.
 * The two spaces agree exactly at zero tilt, which is what keeps every existing call site honest.
 */
object Projection {

    /**
     * How far the eye sits from a window, in window widths. Larger means a gentler perspective; the
     * reference clips read at roughly two window widths away.
     */
    const val DISTANCE_RATIO = 1.9f

    /** The corner order every caller sees: top-left, top-right, bottom-right, bottom-left. */
    private val CORNERS = arrayOf(
        floatArrayOf(0f, 0f),
        floatArrayOf(1f, 0f),
        floatArrayOf(1f, 1f),
        floatArrayOf(0f, 1f)
    )

    /** How far the eye is from a window of this width. */
    fun distance(width: Float): Float = abs(width) * DISTANCE_RATIO

    /**
     * The eight screen coordinates a window covers, in corner order. A zero tilt returns the plain
     * rectangle, so a caller can always draw the quad and never special-case the flat case.
     */
    fun quad(left: Float, top: Float, width: Float, height: Float, tiltDeg: Float): FloatArray {
        val out = FloatArray(8)
        CORNERS.forEachIndexed { index, corner ->
            val point = toScreen(left, top, width, height, tiltDeg, corner[0] * width, corner[1] * height)
            out[index * 2] = point[0]
            out[index * 2 + 1] = point[1]
        }
        return out
    }

    /** One point of a window, in window space, as it appears on the glass. */
    fun toScreen(
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        tiltDeg: Float,
        u: Float,
        v: Float
    ): FloatArray {
        val d = distance(width)
        val centreX = left + width / 2f
        val centreY = top + height / 2f
        val sinT = sin(Math.toRadians(tiltDeg.toDouble())).toFloat()
        val cosT = cos(Math.toRadians(tiltDeg.toDouble())).toFloat()
        val uc = u - width / 2f
        val vc = v - height / 2f
        val depth = d - uc * sinT
        if (abs(depth) < 0.001f) return floatArrayOf(centreX, centreY)
        return floatArrayOf(
            centreX + d * uc * cosT / depth,
            centreY + d * vc / depth
        )
    }

    /**
     * A point on the glass, back in window space. Outside the window this returns coordinates outside
     * 0..width and 0..height rather than failing, so a caller can tell how far outside a tap landed.
     */
    fun toWindow(
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        tiltDeg: Float,
        x: Float,
        y: Float
    ): FloatArray {
        val d = distance(width)
        val centreX = left + width / 2f
        val centreY = top + height / 2f
        val sinT = sin(Math.toRadians(tiltDeg.toDouble())).toFloat()
        val cosT = cos(Math.toRadians(tiltDeg.toDouble())).toFloat()
        val sx = x - centreX
        val sy = y - centreY
        val denominator = d * cosT + sx * sinT
        if (abs(denominator) < 0.001f) return floatArrayOf(-1f, -1f)
        val uc = sx * d / denominator
        val depth = d - uc * sinT
        if (abs(depth) < 0.001f) return floatArrayOf(-1f, -1f)
        val vc = sy * depth / d
        return floatArrayOf(uc + width / 2f, vc + height / 2f)
    }

    /** Whether a point on the glass falls on a window standing at [tiltDeg]. */
    fun contains(
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        tiltDeg: Float,
        x: Float,
        y: Float
    ): Boolean {
        if (tiltDeg == 0f) {
            return x >= left && x <= left + width && y >= top && y <= top + height
        }
        val point = toWindow(left, top, width, height, tiltDeg, x, y)
        return point[0] >= 0f && point[0] <= width && point[1] >= 0f && point[1] <= height
    }

    /**
     * The rectangle a real page or clip view has to occupy before it is turned to match the painted
     * frame: the flat rectangle the window would cover with no tilt. The view is then rotated by the
     * same angle, so the page and its frame stay one surface.
     */
    fun contentRect(left: Float, top: Float, width: Float, height: Float): FloatArray =
        floatArrayOf(left, top, width, height)
}

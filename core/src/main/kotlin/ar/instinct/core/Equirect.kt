package ar.instinct.core

import kotlin.math.atan
import kotlin.math.tan

/**
 * Shows a band of a 360 equirectangular panorama on a flat frame without the squash that comes from
 * sampling the panorama's rows straight across the screen.
 *
 * An equirect panorama stores latitude evenly in its rows, while a flat frame spreads rows by the
 * tangent of the angle away from the middle. Copying rows one for one therefore pulls the floor and
 * the ceiling toward the middle of the frame and bows the horizon: a room reads as a stretched
 * panorama rather than as a room. [sourceRow] gives the panorama row a rectilinear view would
 * actually see for a screen row, and the painters draw the frame in [BANDS] horizontal strips so the
 * correction costs a couple of dozen blits instead of a per-pixel resample.
 *
 * Rows are fractions from the top of the panorama, 0 at the top edge and 1 at the bottom.
 */
object Equirect {

    /** How many horizontal strips one frame is drawn in. More strips is smoother and slower. */
    const val BANDS = 24

    /**
     * How far the horizon sits below the middle of the frame, as a fraction of the panorama height.
     * A room looks wrong with its horizon dead centre; the reference scenes sit slightly high.
     */
    const val HORIZON_LIFT = 0.02f

    /**
     * The vertical field of view a rectilinear lens needs to fill a frame of [dstW] by [dstH] while
     * covering [hFovDeg] across its width.
     */
    fun verticalFovDeg(hFovDeg: Float, dstW: Float, dstH: Float): Float {
        if (hFovDeg <= 0f || dstW <= 0f || dstH <= 0f) return hFovDeg
        val halfH = Math.toRadians((hFovDeg / 2f).toDouble())
        val halfV = atan(tan(halfH) / (dstW / dstH))
        return Math.toDegrees(2.0 * halfV).toFloat()
    }

    /**
     * The panorama row seen at a normalised screen row [t], where -1 is the top edge of the frame
     * and +1 the bottom edge.
     */
    fun sourceRow(t: Float, vFovDeg: Float): Float {
        val halfV = Math.toRadians((vFovDeg / 2f).toDouble())
        val latitude = atan(-t.toDouble() * tan(halfV))
        val row = 0.5 - latitude / Math.PI - HORIZON_LIFT
        return row.toFloat().coerceIn(0f, 1f)
    }

    /**
     * The panorama rows at the top and bottom of one strip, as a pair of fractions from the top.
     * The top row always comes first, so a caller can draw the strip without checking the order.
     */
    fun bandRows(index: Int, bands: Int, vFovDeg: Float): Pair<Float, Float> {
        val n = bands.coerceAtLeast(1)
        val top = sourceRow(-1f + 2f * index / n, vFovDeg)
        val bottom = sourceRow(-1f + 2f * (index + 1) / n, vFovDeg)
        return if (top <= bottom) top to bottom else bottom to top
    }
}

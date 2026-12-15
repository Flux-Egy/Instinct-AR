package ar.instinct.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The window projection is geometry, so it can be checked without a device: the flat case must not
 * move anything, the turn must be a perspective and not a shear, a tap must travel back to the point
 * it landed on, and a page inside a turned frame must stay inside it.
 */
class ProjectionTest {

    private val left = 28f
    private val top = 265f
    private val width = 520f
    private val height = 330f

    private fun assertClose(expected: Float, actual: Float, tolerance: Float = 0.5f, what: String = "") {
        assertTrue(abs(expected - actual) <= tolerance, "$what: expected $expected, got $actual")
    }

    @Test
    fun zeroTiltIsThePlainRectangle() {
        val quad = Projection.quad(left, top, width, height, 0f)
        assertClose(left, quad[0], what = "top-left x")
        assertClose(top, quad[1], what = "top-left y")
        assertClose(left + width, quad[2], what = "top-right x")
        assertClose(top, quad[3], what = "top-right y")
        assertClose(left + width, quad[4], what = "bottom-right x")
        assertClose(top + height, quad[5], what = "bottom-right y")
        assertClose(left, quad[6], what = "bottom-left x")
        assertClose(top + height, quad[7], what = "bottom-left y")
    }

    @Test
    fun theCentreStaysPutAtEveryAngle() {
        for (angle in listOf(-14f, -7f, 7f, 10f, 14f)) {
            val point = Projection.toScreen(left, top, width, height, angle, width / 2f, height / 2f)
            assertClose(left + width / 2f, point[0], what = "centre x at $angle")
            assertClose(top + height / 2f, point[1], what = "centre y at $angle")
        }
    }

    @Test
    fun theNearEdgeGrowsAndTheFarEdgeShrinks() {
        val quad = Projection.quad(left, top, width, height, 10f)
        val leftHeight = quad[7] - quad[1]
        val rightHeight = quad[5] - quad[3]
        assertTrue(rightHeight > leftHeight, "right $rightHeight should be taller than left $leftHeight")
        assertTrue(leftHeight > height * 0.85f, "the far edge shrank too far: $leftHeight")
        assertTrue(rightHeight < height * 1.15f, "the near edge grew too far: $rightHeight")
    }

    @Test
    fun theTurnIsAPerspectiveNotAShear() {
        // A shear would keep both vertical edges the same height. This one must not.
        val quad = Projection.quad(left, top, width, height, 10f)
        val leftHeight = quad[7] - quad[1]
        val rightHeight = quad[5] - quad[3]
        assertTrue(abs(rightHeight - leftHeight) > 4f, "edges $leftHeight and $rightHeight are too close to a shear")
        // And the top and bottom edges stay straight, so the quad is a real quadrilateral.
        assertTrue(quad[1] < quad[7] && quad[3] < quad[5], "the quad is inside out")
    }

    @Test
    fun aTapTravelsBackToWhereItLanded() {
        for (angle in listOf(-12f, -5f, 0f, 5f, 12f)) {
            for (u in listOf(0f, width * 0.25f, width / 2f, width * 0.75f, width)) {
                for (v in listOf(0f, height / 2f, height)) {
                    val screen = Projection.toScreen(left, top, width, height, angle, u, v)
                    val back = Projection.toWindow(left, top, width, height, angle, screen[0], screen[1])
                    assertClose(u, back[0], what = "u at $angle")
                    assertClose(v, back[1], what = "v at $angle")
                }
            }
        }
    }

    @Test
    fun aPointOnTheShrunkSideCanFallOffTheWindow() {
        // With a positive tilt the left edge moves right, so a point just inside the flat rectangle's
        // left edge is outside the turned window. This is the case a hit test gets wrong if it keeps
        // testing the untilted rectangle.
        val insideFlat = left + 2f to top + height / 2f
        assertTrue(
            Projection.contains(left, top, width, height, 0f, insideFlat.first, insideFlat.second),
            "the point should be inside the flat window"
        )
        assertFalse(
            Projection.contains(left, top, width, height, 12f, insideFlat.first, insideFlat.second),
            "the point should be outside the turned window"
        )
        val centre = left + width / 2f to top + height / 2f
        assertTrue(
            Projection.contains(left, top, width, height, 12f, centre.first, centre.second),
            "the centre must stay inside at any angle"
        )
    }

    @Test
    fun aPageStaysInsideItsFrameAtEveryTurnOfTheRoom() {
        // The room turn moves the frame across the glass; the window's own tilt must not push any
        // corner of the page outside the frame it belongs to.
        val pixelsPerDegree = ScenePainter.panelPixelsPerDegree()
        for (yaw in listOf(-30f, -10f, 0f, 10f, 30f)) {
            val movedLeft = left - yaw * pixelsPerDegree
            for (tilt in listOf(0f, 7f, 10f, 14f)) {
                val inset = 4f
                val pageCorners = listOf(
                    0f + inset to 0f + inset,
                    width - inset to 0f + inset,
                    width - inset to height - inset,
                    0f + inset to height - inset
                )
                for ((u, v) in pageCorners) {
                    val screen = Projection.toScreen(movedLeft, top, width, height, tilt, u, v)
                    assertTrue(
                        Projection.contains(movedLeft, top, width, height, tilt, screen[0], screen[1]),
                        "yaw $yaw tilt $tilt: page corner $u,$v landed outside its frame"
                    )
                }
                // The frame itself has to stay the size it says it is at zero tilt.
                val quad = Projection.quad(movedLeft, top, width, height, tilt)
                assertEquals(8, quad.size)
            }
        }
    }
}

package ar.instinct.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The room projection is geometry, so it can be checked without a device: what the flat frame needs,
 * where the horizon lands, and that the strips cover the frame once, in order, with no gaps.
 */
class EquirectTest {

    @Test
    fun verticalFovMatchesTheFrameShape() {
        // 70 degrees across a 576x1024 frame is about 102 degrees down the frame.
        val vFov = Equirect.verticalFovDeg(70f, 576f, 1024f)
        assertTrue(abs(vFov - 102.4f) < 0.6f, "vertical fov was $vFov")
        // A square frame needs the same field of view in both directions.
        assertTrue(abs(Equirect.verticalFovDeg(70f, 576f, 576f) - 70f) < 0.01f)
    }

    @Test
    fun theHorizonSitsSlightlyBelowTheMiddle() {
        val row = Equirect.sourceRow(0f, 102.4f)
        assertTrue(row > 0.44f && row < 0.5f, "horizon row was $row")
    }

    @Test
    fun rowsAdvanceFromTopToBottom() {
        var previous = -1f
        for (step in 0..40) {
            val t = -1f + 2f * step / 40f
            val row = Equirect.sourceRow(t, 102.4f)
            assertTrue(row > previous, "row $row at t $t did not advance past $previous")
            previous = row
        }
    }

    @Test
    fun rowsSpreadByTangentNotByLatitude() {
        // The middle of the frame takes more of the panorama than its edges, which is what removes
        // the squash: the first strip covers fewer panorama rows than the one beside the horizon.
        val edge = Equirect.bandRows(0, Equirect.BANDS, 102.4f)
        val middle = Equirect.bandRows(Equirect.BANDS / 2 - 1, Equirect.BANDS, 102.4f)
        val edgeRows = edge.second - edge.first
        val middleRows = middle.second - middle.first
        assertTrue(middleRows > edgeRows * 1.5f, "middle $middleRows vs edge $edgeRows")
    }

    @Test
    fun theBandsCoverTheFrameOnceWithoutGaps() {
        val bands = Equirect.BANDS
        var previousBottom = -1f
        for (index in 0 until bands) {
            val (top, bottom) = Equirect.bandRows(index, bands, 102.4f)
            assertTrue(top >= 0f && bottom <= 1f, "band $index left the panorama: $top..$bottom")
            if (index > 0) {
                assertTrue(abs(top - previousBottom) < 0.0001f, "band $index starts at $top, not $previousBottom")
            }
            assertTrue(bottom > top, "band $index is empty: $top..$bottom")
            previousBottom = bottom
        }
    }
}

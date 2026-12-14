package ar.instinct.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Dwell timing from 02 00:21.7-00:23.7: a pie fill that fires once, then waits until the gaze
 * target changes before it can fire again. The reference never shows the completed press, so the
 * fire moment is INFERRED (see docs/UI-SPEC.md section 6).
 */
class DwellController(private val dwellMs: Long = Spec.DWELL_MS) {
    var target: String? = null
        private set
    var progress: Float = 0f
        private set
    private var elapsedMs = 0L
    private var firedFor: String? = null

    var fireCount: Int = 0
        private set

    /** Returns true on the single frame where the dwell completes. */
    fun update(targetId: String?, dtMs: Long): Boolean {
        if (targetId == null) {
            target = null
            elapsedMs = 0L
            progress = 0f
            firedFor = null
            return false
        }
        if (targetId != target) {
            target = targetId
            elapsedMs = 0L
            progress = 0f
            firedFor = null
        }
        if (firedFor == targetId) {
            progress = 1f
            return false
        }
        elapsedMs += max(0L, dtMs)
        progress = min(1f, elapsedMs.toFloat() / dwellMs.toFloat())
        if (elapsedMs >= dwellMs) {
            firedFor = targetId
            fireCount++
            return true
        }
        return false
    }

    fun cancel() {
        target = null
        elapsedMs = 0L
        progress = 0f
        firedFor = null
    }
}

enum class GrabTarget { NONE, HANDLE, CORNER, CONTROL_PILL }

/**
 * Hit targets and drag maths for the gestures at 07 00:03.75-00:07.75.
 * All coordinates are reference-frame pixels.
 */
object Gestures {
    const val CORNER_HIT = 34f
    const val HANDLE_HIT_H = 34f

    fun hitPanel(panel: Panel, x: Float, y: Float): Boolean =
        x >= panel.left && x <= panel.right && y >= panel.top && y <= panel.bottom

    fun hitHandle(panel: Panel, x: Float, y: Float): Boolean {
        val hx = panel.centerX
        val hy = panel.bottom - Spec.HANDLE_H
        return abs(x - hx) <= Spec.HANDLE_W / 2f + 12f && abs(y - hy) <= HANDLE_HIT_H
    }

    fun hitCorner(panel: Panel, x: Float, y: Float): Boolean =
        abs(x - panel.right) <= CORNER_HIT && abs(y - panel.bottom) <= CORNER_HIT

    fun hitControlPill(panel: Panel, x: Float, y: Float): Boolean =
        abs(x - panel.centerX) <= Spec.CONTROL_PILL_W / 2f &&
            abs(y - panel.pillCenterY()) <= Spec.CONTROL_PILL_H / 2f + 8f

    /** Handle first, then corner, then pill, then the panel body. */
    fun resolve(panel: Panel, x: Float, y: Float): GrabTarget = when {
        hitHandle(panel, x, y) -> GrabTarget.HANDLE
        hitCorner(panel, x, y) -> GrabTarget.CORNER
        hitControlPill(panel, x, y) -> GrabTarget.CONTROL_PILL
        else -> GrabTarget.NONE
    }

    fun move(panel: Panel, dx: Float, dy: Float): Panel =
        panel.copy(centerX = panel.centerX + dx, centerY = panel.centerY + dy)

    /**
     * Corner drag keeps the aspect ratio: the corner follows the pinch and the panel grows or
     * shrinks in both axes. Clamped so a panel never inverts or collapses.
     */
    fun resize(panel: Panel, dx: Float, dy: Float): Panel {
        val targetW = max(Spec.MIN_PANEL_W, panel.width + dx)
        val targetH = max(Spec.MIN_PANEL_H, panel.height + dy)
        val aspect = if (panel.aspect <= 0f) 1f else panel.aspect
        // Take the axis the hand moved most, so the panel follows the hand rather than fighting it.
        val byWidth = abs(dx) >= abs(dy)
        var w = if (byWidth) targetW else targetH * aspect
        var h = if (byWidth) targetW / aspect else targetH
        if (w < Spec.MIN_PANEL_W) {
            w = Spec.MIN_PANEL_W
            h = w / aspect
        }
        if (h < Spec.MIN_PANEL_H) {
            h = Spec.MIN_PANEL_H
            w = h * aspect
        }
        return panel.copy(
            centerX = panel.left + w / 2f,
            centerY = panel.top + h / 2f,
            width = w,
            height = h
        )
    }

    /** Launcher icon centres for a page, in reference-frame pixels. */
    fun launcherSlots(tileCount: Int): List<Pair<Float, Float>> {
        val rowOne = min(tileCount, 5)
        val rowTwo = max(0, tileCount - 5)
        val slots = ArrayList<Pair<Float, Float>>(tileCount)
        fun row(y: Float, count: Int) {
            val total = (count - 1) * Spec.ICON_PITCH_X
            val startX = Spec.REF_W / 2f - total / 2f
            for (i in 0 until count) slots.add(startX + i * Spec.ICON_PITCH_X to y)
        }
        row(Spec.ICON_ROW1_Y, rowOne)
        if (rowTwo > 0) row(Spec.ICON_ROW2_Y, rowTwo)
        return slots
    }
}

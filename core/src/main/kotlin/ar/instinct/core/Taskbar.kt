package ar.instinct.core

import kotlin.math.max
import kotlin.math.min

/**
 * The strip along the bottom of the room that lists every open window.
 *
 * Geometry, labels and paint live together here, the way a chrome style keeps its own geometry beside
 * its own paint, so the slot a finger lands on is the slot that was drawn. [Touch] reads [slots] for
 * the hit boxes and [paint] draws the same rectangles; neither derives a pitch of its own.
 *
 * The strip is reserved room rather than an overlay the windows float over: the desktop's floor is its
 * top edge, so a window can never be dragged across it and hide the way back to itself. It exists only
 * while at least one window is open.
 */
object Taskbar {

    /** One entry in the strip: which window it stands for, what it says, and where it sits. */
    data class Slot(
        val windowId: String,
        val kind: WindowKind,
        val minimised: Boolean,
        val focused: Boolean,
        /** The painted slot box. */
        val rect: Frame2,
        /** The whole pitch around the slot, which is its hit box, so two neighbours leave no dead gap. */
        val pitch: Float
    )

    /** The band the strip occupies. The desktop's floor is its top edge. */
    fun strip(): Frame2 = Frame2(0f, Spec.REF_H - ChromeTokens.TASKBAR_H, Spec.REF_W, Spec.REF_H)

    /**
     * One slot per open window, in stacking order so the list does not shuffle under the finger.
     *
     * A slot is a glyph and nothing else. Two windows of the same kind carry the same glyph, and that is
     * allowed to stand: the strip reads left to right in stacking order, the focused window's slot is
     * plated, and a tap raises the window whose slot was touched, so which is which is answered by
     * touching rather than by reading. Numerals were tried and dropped: at every size that fits a slot,
     * Arabic-Indic ١ is a bare stem and reads as a divider, and a label that only works for ٢ is worse
     * than no label.
     */
    fun slots(desktop: Desktop): List<Slot> {
        val windows = desktop.windows.sortedBy { it.z }
        if (windows.isEmpty()) return emptyList()
        val pitch = pitchFor(windows.size)
        val slotW = min(ChromeTokens.TASKBAR_SLOT_W, pitch - 4f)
        val row = strip()
        val rowLeft = (Spec.REF_W - pitch * windows.size) / 2f
        return windows.mapIndexed { index, window ->
            val cx = rowLeft + pitch * index + pitch / 2f
            val cy = row.centerY
            Slot(
                windowId = window.id,
                kind = window.kind,
                minimised = window.minimized,
                focused = desktop.isFocused(window.id),
                rect = Frame2(
                    cx - slotW / 2f,
                    cy - ChromeTokens.TASKBAR_SLOT_H / 2f,
                    cx + slotW / 2f,
                    cy + ChromeTokens.TASKBAR_SLOT_H / 2f
                ),
                pitch = pitch
            )
        }
    }

    /**
     * The distance between slot centres.
     *
     * Seven slots fit at the normal pitch. Past that the pitch closes up until the fingertip floor
     * would be broken, and the strip stops taking new slots: eleven is the most the frame holds.
     */
    private fun pitchFor(count: Int): Float {
        if (count <= (Spec.REF_W / ChromeTokens.TASKBAR_PITCH).toInt()) return ChromeTokens.TASKBAR_PITCH
        return max(Touch.minTargetRef(Spec.REF_W), (Spec.REF_W - 24f) / count)
    }

    /** How many windows the strip can list before the fingertip floor stops it. */
    fun capacity(): Int = (Spec.REF_W / Touch.minTargetRef(Spec.REF_W)).toInt()

    /** Draws the strip and its slots. Windows are already on the canvas: this sits in front of them. */
    fun paint(c: Canvas2D, desktop: Desktop) {
        if (desktop.windows.isEmpty()) return
        val strip = strip()
        c.fillRoundRect(strip.left, strip.top, strip.right, strip.bottom, 0f, Palette.CHROME_FILL_STRONG)
        c.line(strip.left, strip.top, strip.right, strip.top, Palette.OVERLAY_SOFT, Theme.STROKE_HAIRLINE)
        for (slot in slots(desktop)) {
            val r = slot.rect
            // The focused window's slot carries a plate, so the strip says which window is in front
            // without the user having to look up at the desktop.
            if (slot.focused) {
                c.fillRoundRect(r.left, r.top, r.right, r.bottom, ChromeTokens.WINDOW_RADIUS, Palette.OVERLAY_SOFT)
            }
            val ink = if (slot.minimised) Palette.GLYPH_DIM else Palette.GLYPH
            Glyphs.kindGlyph(c, slot.kind, r.centerX, r.centerY, ChromeTokens.TASKBAR_GLYPH, ink)
        }
    }
}

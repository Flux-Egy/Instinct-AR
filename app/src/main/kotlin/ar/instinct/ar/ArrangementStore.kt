package ar.instinct.ar

import android.content.Context
import ar.instinct.core.Panel
import ar.instinct.core.Spec

/** Where the user left a panel. A panel that forgets its place every launch is not a workspace. */
class ArrangementStore(context: Context) {

    private val prefs = context.getSharedPreferences("arrangement", Context.MODE_PRIVATE)

    fun save(panel: Panel) {
        prefs.edit()
            .putFloat(KEY_CX, panel.centerX)
            .putFloat(KEY_CY, panel.centerY)
            .putFloat(KEY_W, panel.width)
            .putFloat(KEY_H, panel.height)
            .apply()
    }

    /** The saved geometry, or null when nothing was saved or the numbers do not fit the frame. */
    fun load(): PanelGeometry? {
        if (!prefs.contains(KEY_CX)) return null
        val cx = prefs.getFloat(KEY_CX, Spec.REF_W / 2f)
        val cy = prefs.getFloat(KEY_CY, 430f)
        val w = prefs.getFloat(KEY_W, 520f).coerceIn(Spec.MIN_PANEL_W, Spec.REF_W)
        val h = prefs.getFloat(KEY_H, 330f).coerceIn(Spec.MIN_PANEL_H, Spec.REF_H)
        val safeX = cx.coerceIn(w / 2f, Spec.REF_W - w / 2f)
        val safeY = cy.coerceIn(h / 2f, Spec.REF_H - h / 2f)
        return PanelGeometry(safeX, safeY, w, h)
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_CX = "web.centerX"
        const val KEY_CY = "web.centerY"
        const val KEY_W = "web.width"
        const val KEY_H = "web.height"
    }
}

data class PanelGeometry(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
)

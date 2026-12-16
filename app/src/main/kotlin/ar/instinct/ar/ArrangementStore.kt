package ar.instinct.ar

import android.content.Context
import ar.instinct.core.Panel
import ar.instinct.core.Spec
import ar.instinct.core.Window
import ar.instinct.core.WindowKind
import ar.instinct.core.WindowShape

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

    /**
     * Where the windows were, and which room they stood in. The user opens a browser window beside a
     * clip, moves both, and comes back to a phone that restarted: a workspace that forgets that is not
     * a workspace, it is a demo. One record per window, fields separated by a control character so a
     * url with a slash or a colon in it cannot break the record.
     */
    fun saveWindows(windows: List<Window>, environment: String?) {
        val records = windows.joinToString("\n") { w ->
            listOf(
                w.id, w.kind.name, w.appId, w.title, w.contentUrl ?: "", w.packageName ?: "",
                w.centerX.toString(), w.centerY.toString(), w.width.toString(), w.height.toString(),
                w.shape.name, w.z.toString(), w.tiltDeg.toString(), w.minimized.toString()
            ).joinToString(SEP)
        }
        prefs.edit()
            .putString(KEY_WINDOWS, records)
            .putString(KEY_ENV, environment ?: "")
            .apply()
    }

    /** The saved windows and room, or null when nothing was saved or nothing in it can be read. */
    fun loadWindows(): SavedWindows? {
        val raw = prefs.getString(KEY_WINDOWS, null)
        if (raw.isNullOrBlank()) return null
        val windows = raw.lines().mapNotNull { line ->
            val f = line.split(SEP)
            if (f.size < 14) return@mapNotNull null
            val kind = runCatching { WindowKind.valueOf(f[1]) }.getOrNull() ?: return@mapNotNull null
            val cx = f[6].toFloatOrNull() ?: return@mapNotNull null
            val cy = f[7].toFloatOrNull() ?: return@mapNotNull null
            val w = (f[8].toFloatOrNull() ?: 0f).coerceIn(Spec.MIN_PANEL_W, Spec.REF_W)
            val h = (f[9].toFloatOrNull() ?: 0f).coerceIn(Spec.MIN_PANEL_H, Spec.REF_H)
            Window(
                id = f[0],
                kind = kind,
                title = f[3],
                centerX = cx.coerceIn(w / 2f, Spec.REF_W - w / 2f),
                centerY = cy.coerceIn(h / 2f, Spec.REF_H - h / 2f),
                width = w,
                height = h,
                shape = runCatching { WindowShape.valueOf(f[10]) }.getOrDefault(WindowShape.WIDE),
                z = f[11].toIntOrNull() ?: 0,
                appId = f[2],
                contentUrl = f[4].ifBlank { null },
                packageName = f[5].ifBlank { null },
                tiltDeg = f[12].toFloatOrNull() ?: 0f,
                minimized = f[13].toBoolean(),
                tabs = if (kind == WindowKind.WEB) listOf("جوجل", "الأخبار", "فيديو") else emptyList(),
                controlBar = kind == WindowKind.VIDEO
            )
        }
        if (windows.isEmpty()) return null
        return SavedWindows(windows, prefs.getString(KEY_ENV, "")?.ifBlank { null })
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_CX = "web.centerX"
        const val KEY_CY = "web.centerY"
        const val KEY_W = "web.width"
        const val KEY_H = "web.height"
        const val KEY_WINDOWS = "windows"
        const val KEY_ENV = "environment"
        /** Unit separator: it cannot appear in a url, a title or a package name. */
        const val SEP = "\u001f"
    }
}

data class SavedWindows(
    val windows: List<Window>,
    val environment: String?
)

data class PanelGeometry(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
)

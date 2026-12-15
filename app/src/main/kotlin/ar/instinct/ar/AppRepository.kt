package ar.instinct.ar

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/**
 * Reads the apps actually installed on the device, so the launcher shows real icons instead of
 * stand-in marks. Nothing is bundled: the icons are the ones the device already has.
 */
class AppRepository(private val context: Context) {

    data class Entry(val packageName: String, val label: String)

    private val iconCache = HashMap<String, Bitmap?>()

    fun launchableApps(): List<Entry> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val manager = context.packageManager
        val resolved: List<ResolveInfo> = try {
            manager.queryIntentActivities(intent, 0)
        } catch (error: Exception) {
            emptyList()
        }
        val seen = HashSet<String>()
        val entries = ArrayList<Entry>(resolved.size)
        for (info in resolved) {
            val packageName = info.activityInfo?.packageName ?: continue
            if (packageName == context.packageName) continue
            if (!seen.add(packageName)) continue
            val label = info.loadLabel(manager)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
            entries.add(Entry(packageName, label))
        }
        return entries.sortedBy { it.label.lowercase() }
    }

    /**
     * The launcher's real content: one tile per installed launchable app, each carrying its package
     * so the painter draws that app's own icon. Pinned packages come first in the order the user
     * picked them, everything else follows alphabetically.
     */
    fun launcherTiles(pinned: List<String>): List<ar.instinct.core.LauncherTile> {
        val entries = launchableApps()
        val byPackage = entries.associateBy { it.packageName }
        fun tile(entry: Entry) = ar.instinct.core.LauncherTile(
            id = "app:${entry.packageName}",
            label = entry.label,
            glyph = ar.instinct.core.TileGlyph.CHAT,
            fill = 0xFF2A2A2E.toInt(),
            packageName = entry.packageName
        )
        val pinnedTiles = pinned.mapNotNull { byPackage[it] }.map(::tile)
        val rest = entries.filterNot { it.packageName in pinned }.map(::tile)
        return pinnedTiles + rest
    }

    fun icon(packageName: String): Bitmap? {
        if (iconCache.containsKey(packageName)) return iconCache[packageName]
        val manager = context.packageManager
        val drawable: Drawable? = try {
            manager.getApplicationIcon(packageName)
        } catch (error: Exception) {
            null
        }
        val bitmap = drawable?.let { toBitmap(it) }
        iconCache[packageName] = bitmap
        return bitmap
    }

    fun open(packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (error: Exception) {
            false
        }
    }

    fun labelOf(packageName: String): String = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (error: PackageManager.NameNotFoundException) {
        packageName
    }

    private fun toBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val size = ICON_PX
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    companion object {
        private const val ICON_PX = 192
    }
}

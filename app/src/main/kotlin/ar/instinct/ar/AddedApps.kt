package ar.instinct.ar

import android.content.Context
import ar.instinct.core.LauncherTile
import ar.instinct.core.TileGlyph

/**
 * Remembers which of the user's own apps he added to the launcher, so the list survives a restart.
 * Stored as package names in SharedPreferences; nothing else is kept.
 */
class AddedApps(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun packages(): List<String> = prefs.getStringSet(KEY, emptySet())?.toList()?.sorted() ?: emptyList()

    fun add(packageName: String) {
        val next = (packages() + packageName).distinct()
        prefs.edit().putStringSet(KEY, next.toSet()).apply()
    }

    fun remove(packageName: String) {
        prefs.edit().putStringSet(KEY, (packages() - packageName).toSet()).apply()
    }

    fun tiles(repository: AppRepository): List<LauncherTile> = packages().map { packageName ->
        LauncherTile(
            id = "app:$packageName",
            label = repository.labelOf(packageName),
            glyph = TileGlyph.CHAT,
            fill = 0xFF2A2A2E.toInt(),
            packageName = packageName
        )
    }

    companion object {
        private const val PREFS = "instinct_ar_launcher"
        private const val KEY = "added_packages"
    }
}

package de.trailscape.app.indoor

import android.content.Context
import de.trailscape.core.indoor.RiderProgression

/**
 * Speichert Zwift-Fortschritt (XP, Level, Drops, absolvierte Strecken)
 * rein lokal in SharedPreferences (kein Konto, keine Cloud).
 */
class ProgressionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): RiderProgression {
        val xp = prefs.getLong(KEY_XP, 0L).coerceAtLeast(0L)
        val drops = prefs.getLong(KEY_DROPS, 0L).coerceAtLeast(0L)
        val routes = prefs.getStringSet(KEY_ROUTES, emptySet()).orEmpty()
        return RiderProgression(totalXp = xp, totalDrops = drops, completedRoutes = routes)
    }

    fun save(progression: RiderProgression) {
        prefs.edit()
            .putLong(KEY_XP, progression.totalXp.coerceAtLeast(0L))
            .putLong(KEY_DROPS, progression.totalDrops.coerceAtLeast(0L))
            .putStringSet(KEY_ROUTES, progression.completedRoutes)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "trailscape.indoor.progression"
        private const val KEY_XP = "total_xp"
        private const val KEY_DROPS = "total_drops"
        private const val KEY_ROUTES = "completed_routes"
    }
}

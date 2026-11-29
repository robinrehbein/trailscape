package de.trailscape.app.indoor

import android.content.Context
import de.trailscape.core.indoor.LibraryWorkout
import de.trailscape.core.indoor.WorkoutCodec

/**
 * Speichert nutzerdefinierte und importierte Workouts (`.zwo`, `.mrc`, `.erg`)
 * lokal in SharedPreferences.
 */
class WorkoutStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCustom(): List<LibraryWorkout> {
        val raw = prefs.getString(KEY_CUSTOM_WORKOUTS, null) ?: return emptyList()
        return WorkoutCodec.decodeCustomList(raw)
    }

    fun saveCustom(workout: LibraryWorkout): List<LibraryWorkout> {
        val current = loadCustom().filterNot { it.id == workout.id } + workout.copy(isCustom = true)
        prefs.edit().putString(KEY_CUSTOM_WORKOUTS, WorkoutCodec.encodeCustomList(current)).apply()
        return current
    }

    fun deleteCustom(id: String): List<LibraryWorkout> {
        val current = loadCustom().filterNot { it.id == id }
        prefs.edit().putString(KEY_CUSTOM_WORKOUTS, WorkoutCodec.encodeCustomList(current)).apply()
        return current
    }

    companion object {
        private const val PREFS_NAME = "trailscape.indoor.workouts"
        private const val KEY_CUSTOM_WORKOUTS = "custom_list_v1"
    }
}

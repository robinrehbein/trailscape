package de.trailscape.app.data

import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutCodec
import de.trailscape.core.indoor.LibraryWorkout
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lokaler, dateigestuetzter Speicher fuer selbst erstellte und importierte
 * Intervall-Workouts (`<filesDir>/workouts/custom_workouts.json`).
 *
 * Rein lokal ohne Konto oder Telemetrie; schreibt atomar ueber `.tmp` + Rename.
 * Bewusst ohne Android-Import, damit reine JVM-Tests ([CustomWorkoutStoreTest])
 * ohne Robolectric laufen koennen.
 */
class CustomWorkoutStore(private val dir: File) {

    private val _workouts = MutableStateFlow<List<CustomWorkout>>(emptyList())
    val workouts: StateFlow<List<CustomWorkout>> = _workouts.asStateFlow()

    @Volatile
    private var loaded = false

    private fun storageFile(): File = File(dir, FILE_NAME)

    @Synchronized
    fun loadAll(): List<CustomWorkout> {
        val file = storageFile()
        val list = if (file.isFile) {
            runCatching { CustomWorkoutCodec.decodeList(file.readText(Charsets.UTF_8)) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        loaded = true
        _workouts.value = list
        return list
    }

    @Synchronized
    fun ensureLoaded(): List<CustomWorkout> =
        if (loaded) _workouts.value else loadAll()

    @Synchronized
    fun getById(id: String): CustomWorkout? =
        ensureLoaded().firstOrNull { it.id == id }

    @Synchronized
    fun save(workout: CustomWorkout): List<CustomWorkout> {
        val errors = CustomWorkoutCodec.validate(workout)
        require(errors.isEmpty()) { "Invalid custom workout: ${errors.joinToString()}" }
        val normalized = workout.copy(
            id = workout.id.trim(),
            name = workout.name.trim(),
            description = workout.description.trim(),
        )
        val existing = ensureLoaded()
        val idx = existing.indexOfFirst { it.id == normalized.id }
        val updated = if (idx >= 0) {
            existing.toMutableList().apply { set(idx, normalized) }
        } else {
            listOf(normalized) + existing
        }
        writeList(updated)
        loaded = true
        _workouts.value = updated
        return updated
    }

    /** Wie [save], meldet aber einen Fehlschlag (ungueltig, Speicher voll) statt zu werfen. */
    fun trySave(workout: CustomWorkout): Boolean = runCatching { save(workout) }.isSuccess

    @Synchronized
    fun saveAllIfAbsent(workouts: List<CustomWorkout>): List<CustomWorkout> {
        if (workouts.isEmpty()) return ensureLoaded()
        val current = ensureLoaded().toMutableList()
        val existingIds = current.mapTo(HashSet()) { it.id }
        var changed = false
        for (w in workouts) {
            if (w.id !in existingIds && CustomWorkoutCodec.isValid(w)) {
                current += w
                existingIds += w.id
                changed = true
            }
        }
        if (changed) {
            writeList(current)
            loaded = true
            _workouts.value = current
        }
        return current
    }

    /** Macht [delete] rueckgaengig: dasselbe Workout wieder an seiner alten Stelle. */
    @Synchronized
    fun restore(workout: CustomWorkout, index: Int): List<CustomWorkout> {
        val current = ensureLoaded()
        if (current.any { it.id == workout.id }) return current
        val updated = current.toMutableList().apply { add(index.coerceIn(0, size), workout) }
        writeList(updated)
        _workouts.value = updated
        return updated
    }

    @Synchronized
    fun delete(id: String): List<CustomWorkout> {
        val updated = ensureLoaded().filterNot { it.id == id }
        writeList(updated)
        loaded = true
        _workouts.value = updated
        return updated
    }

    fun asLibraryWorkouts(): List<LibraryWorkout> =
        ensureLoaded().map { it.toLibraryWorkout() }

    private fun writeList(workouts: List<CustomWorkout>) {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val payload = CustomWorkoutCodec.encodeList(workouts)
        val file = storageFile()
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        const val DIR_NAME: String = "workouts"
        const val FILE_NAME: String = "custom_workouts.json"
    }
}

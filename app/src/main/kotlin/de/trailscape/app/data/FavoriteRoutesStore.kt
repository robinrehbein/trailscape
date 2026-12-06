package de.trailscape.app.data

import de.trailscape.core.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull

/**
 * Speichert lokal die IDs der als „Hausrunde“ angehefteten Touren oder
 * Planungen — ohne das v1-JSON-Schema von `Ride` anzutasten.
 */
class FavoriteRoutesStore(private val keyValueStore: KeyValueStore) {

    private val _pinnedIds = MutableStateFlow(read())

    /** Menge aller aktuell angehefteten Tour-/Planungs-IDs. */
    val pinnedIds: StateFlow<Set<String>> = _pinnedIds.asStateFlow()

    fun isPinned(rideId: String): Boolean = rideId in _pinnedIds.value

    fun toggle(rideId: String): Boolean {
        var nowPinned = false
        update { current ->
            if (rideId in current) {
                nowPinned = false
                current - rideId
            } else {
                nowPinned = true
                current + rideId
            }
        }
        return nowPinned
    }

    fun setPinned(rideId: String, pinned: Boolean) {
        update { current ->
            if (pinned) current + rideId else current - rideId
        }
    }

    /** Entfernt verwaiste IDs (z. B. nach endgueltigem Loeschen einer Tour). */
    fun retainAll(existingIds: Set<String>) {
        update { current -> current.intersect(existingIds) }
    }

    private fun update(transform: (Set<String>) -> Set<String>) {
        while (true) {
            val old = _pinnedIds.value
            val next = transform(old)
            if (next == old) return
            if (_pinnedIds.compareAndSet(old, next)) {
                runCatching { keyValueStore.setString(STORAGE_KEY, encode(next)) }
                return
            }
        }
    }

    private fun read(): Set<String> =
        decode(runCatching { keyValueStore.getString(STORAGE_KEY) }.getOrNull())

    companion object {
        const val STORAGE_KEY: String = "trailscape.favorite_route_ids"

        val shared: FavoriteRoutesStore by lazy { FavoriteRoutesStore(AppServices.keyValueStore) }

        internal fun encode(ids: Set<String>): String =
            buildJsonArray {
                ids.sorted().forEach { add(JsonPrimitive(it)) }
            }.toString()

        internal fun decode(raw: String?): Set<String> {
            if (raw.isNullOrBlank()) return emptySet()
            val arr = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptySet()
            return arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull?.takeIf(String::isNotBlank) }
                .toSet()
        }
    }
}

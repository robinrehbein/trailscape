package de.trailscape.app.data

import de.trailscape.core.KeyValueStore
import de.trailscape.core.PlanDayOverride
import de.trailscape.core.decodePlanDayOverrides
import de.trailscape.core.encodePlanDayOverrides
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Speichert nutzerseitige Tagesverschiebungen/-tausche im Trainingsplan
 * ohne das v1-JSON-Schema von `TrainingPlan` anzutasten.
 */
class PlanOverridesStore(private val keyValueStore: KeyValueStore) {

    private val _overrides = MutableStateFlow(read())
    val overrides: StateFlow<List<PlanDayOverride>> = _overrides.asStateFlow()

    fun moveDay(weekIndex: Int, fromDay: String, toDay: String) {
        if (fromDay == toDay) return
        update { current ->
            current + PlanDayOverride(weekIndex = weekIndex, fromDay = fromDay, toDay = toDay)
        }
    }

    fun clear() {
        update { emptyList() }
    }

    private fun update(transform: (List<PlanDayOverride>) -> List<PlanDayOverride>) {
        while (true) {
            val old = _overrides.value
            val next = transform(old)
            if (next == old) return
            if (_overrides.compareAndSet(old, next)) {
                runCatching { keyValueStore.setString(STORAGE_KEY, encodePlanDayOverrides(next)) }
                return
            }
        }
    }

    private fun read(): List<PlanDayOverride> = read(keyValueStore)

    companion object {
        const val STORAGE_KEY: String = "trailscape.plan.day_overrides"

        /** Der gespeicherte Stand, fuer Stellen ohne ViewModel. Wirft nie. */
        fun read(store: KeyValueStore): List<PlanDayOverride> =
            decodePlanDayOverrides(runCatching { store.getString(STORAGE_KEY) }.getOrNull())
    }
}

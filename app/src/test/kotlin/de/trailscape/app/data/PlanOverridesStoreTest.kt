package de.trailscape.app.data

import de.trailscape.core.KeyValueStore
import de.trailscape.core.PlanDayOverride
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlanOverridesStoreTest {

    private class MemoryKvStore : KeyValueStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun setString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun persistsAndClearsDayOverrides() {
        val kv = MemoryKvStore()
        val store = PlanOverridesStore(kv)
        assertTrue(store.overrides.value.isEmpty())

        store.moveDay(weekIndex = 1, fromDay = "Di", toDay = "Mi")
        assertEquals(listOf(PlanDayOverride(1, "Di", "Mi")), store.overrides.value)

        // Reload from same storage verifies persistence
        val reloaded = PlanOverridesStore(kv)
        assertEquals(listOf(PlanDayOverride(1, "Di", "Mi")), reloaded.overrides.value)

        reloaded.clear()
        assertTrue(reloaded.overrides.value.isEmpty())
    }
}

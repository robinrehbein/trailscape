package de.trailscape.app.data

import de.trailscape.core.KeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FavoriteRoutesStoreTest {

    private class MapKeyValueStore : KeyValueStore {
        private val data = mutableMapOf<String, String>()
        override fun getString(key: String): String? = data[key]
        override fun setString(key: String, value: String) {
            data[key] = value
        }
        override fun remove(key: String) {
            data.remove(key)
        }
    }

    @Test
    fun `toggle, persist and retainAll work cleanly`() {
        val kv = MapKeyValueStore()
        val store = FavoriteRoutesStore(kv)

        assertFalse(store.isPinned("r1"))
        assertTrue(store.toggle("r1"))
        assertTrue(store.isPinned("r1"))
        store.setPinned("r2", true)

        val reloaded = FavoriteRoutesStore(kv)
        assertEquals(setOf("r1", "r2"), reloaded.pinnedIds.value)

        reloaded.retainAll(setOf("r2", "r3"))
        assertEquals(setOf("r2"), reloaded.pinnedIds.value)

        assertFalse(reloaded.toggle("r2"))
        assertTrue(reloaded.pinnedIds.value.isEmpty())
    }

    @Test
    fun `corrupt json yields empty set`() {
        val kv = MapKeyValueStore()
        kv.setString(FavoriteRoutesStore.STORAGE_KEY, "{broken")
        val store = FavoriteRoutesStore(kv)
        assertEquals(emptySet(), store.pinnedIds.value)
    }
}

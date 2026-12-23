package de.trailscape.app.data

import de.trailscape.core.indoor.CustomBlockType
import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutBlock
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomWorkoutStoreTest {

    private val dir: File = createTempDirectory("custom-workout-store-test").toFile()

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun workout(id: String, name: String, ftpPct: Int = 95, cadence: Int? = 90) = CustomWorkout(
        id = id,
        name = name,
        description = "Intervals",
        createdAtMs = 1_780_000_000_000L,
        updatedAtMs = 1_780_000_000_000L,
        blocks = listOf(
            CustomWorkoutBlock(id = "${id}_0", type = CustomBlockType.WARMUP, ftpPercent = 55, durationS = 300),
            CustomWorkoutBlock(id = "${id}_1", type = CustomBlockType.INTERVAL, ftpPercent = ftpPct, durationS = 240, targetCadenceRpm = cadence),
            CustomWorkoutBlock(id = "${id}_2", type = CustomBlockType.COOLDOWN, ftpPercent = 45, durationS = 300),
        ),
    )

    @Test
    fun saveLoadUpdateAndDeletePersistAcrossStoreInstances() {
        val store = CustomWorkoutStore(dir)
        assertTrue(store.loadAll().isEmpty())

        val w1 = workout("cw_1", "VO2max Boost", ftpPct = 115, cadence = 100)
        val w2 = workout("cw_2", "Sweet Spot 20", ftpPct = 90, cadence = null)
        store.save(w1)
        store.save(w2)
        assertTrue(File(dir, CustomWorkoutStore.FILE_NAME).isFile)

        // Fresh store instance reads directly from disk
        val reloaded = CustomWorkoutStore(dir)
        val all = reloaded.loadAll()
        assertEquals(listOf("cw_2", "cw_1"), all.map { it.id })
        assertEquals(100, reloaded.getById("cw_1")?.blocks?.get(1)?.targetCadenceRpm)

        // Update existing workout in-place
        val updatedW1 = w1.copy(name = "VO2max Edited", updatedAtMs = 1_780_000_500_000L)
        reloaded.save(updatedW1)
        assertEquals("VO2max Edited", CustomWorkoutStore(dir).getById("cw_1")?.name)

        // Delete removes workout from disk and StateFlow
        reloaded.delete("cw_2")
        val afterDelete = CustomWorkoutStore(dir).loadAll()
        assertEquals(1, afterDelete.size)
        assertNull(reloaded.getById("cw_2"))
        assertNotNull(reloaded.getById("cw_1"))
    }

    @Test
    fun rejectsInvalidWorkoutAndRecoversFromCorruptFile() {
        val store = CustomWorkoutStore(dir)
        assertFailsWith<IllegalArgumentException> {
            store.save(workout("bad", "   "))
        }

        dir.mkdirs()
        File(dir, CustomWorkoutStore.FILE_NAME).writeText("{corrupt", Charsets.UTF_8)
        assertEquals(emptyList(), store.loadAll())
    }

    @Test
    fun saveAllIfAbsentPreservesExistingAndImportsMissing() {
        val store = CustomWorkoutStore(dir)
        store.save(workout("cw_1", "Keep My Name"))
        store.saveAllIfAbsent(
            listOf(
                workout("cw_1", "Should Not Overwrite"),
                workout("cw_legacy", "Imported Legacy"),
            ),
        )
        assertEquals("Keep My Name", store.getById("cw_1")?.name)
        assertEquals("Imported Legacy", store.getById("cw_legacy")?.name)
    }

    @Test
    fun restoreBringsBackDeletedWorkoutAtItsOldPosition() {
        val store = CustomWorkoutStore(dir)
        store.save(workout("cw_1", "Eins"))
        store.save(workout("cw_2", "Zwei"))
        store.save(workout("cw_3", "Drei"))
        val before = store.loadAll()
        val removed = before[1]

        store.delete(removed.id)
        store.restore(removed, 1)
        store.restore(removed, 1) // doppeltes „Rueckgaengig" bleibt folgenlos

        assertEquals(before, CustomWorkoutStore(dir).loadAll())
    }

    @Test
    fun trySaveReportsInvalidWorkoutInsteadOfThrowing() {
        val store = CustomWorkoutStore(dir)
        assertEquals(false, store.trySave(workout("cw_bad", "x".repeat(200))))
        assertTrue(store.loadAll().isEmpty())
    }
}

package de.trailscape.app.data

import de.trailscape.core.Ride
import de.trailscape.core.RideStats
import de.trailscape.core.RideTombstone
import de.trailscape.core.TrackPoint
import de.trailscape.core.buildBackupJson
import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.planSync
import de.trailscape.core.RemoteRideSummary
import de.trailscape.core.toLocalRideSummary
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests fuer [BackupRestorer] auf einem echten [RideStorage]. */
class BackupRestorerTest {

    private val dir: File = createTempDirectory("restore-test").toFile()
    private val storage = RideStorage(dir)
    private val tombstones = TombstoneStore(dir)
    private val restorer = BackupRestorer(storage, tombstones, now = { 50_000L })

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun ride(id: String, updatedAt: Long = 2_000L, name: String = "Tour $id") = Ride(
        id = id,
        name = name,
        createdAt = 1_000L,
        updatedAt = updatedAt,
        points = (0 until 3).map { TrackPoint(lat = 48.0 + it * 0.001, lon = 11.0, time = 1_000L + it) },
        stats = RideStats(distanceKm = 1.0, ascentM = 0.0, descentM = 0.0),
    )

    private fun restore(text: String, existing: Set<String> = emptySet()) =
        restorer.restore({ text.byteInputStream() }, existing, CoreTextsDe)

    private fun storedIds() = RideStorage(dir).listSummaries().summaries.map { it.id }.toSet()

    @Test
    fun `updatedAt bleibt, damit der Sync neuere Server-Fassungen nicht ueberschreibt`() {
        restore(buildBackupJson(listOf(ride("a"), ride("geloescht")), null))
        assertEquals(2_000L, storage.loadRide("a")?.updatedAt)

        val plan = planSync(
            local = storage.listSummaries().summaries.map { it.toLocalRideSummary() },
            remote = listOf(
                RemoteRideSummary("a", updatedAt = 3_000L),
                RemoteRideSummary("geloescht", deleted = true, deletedAt = 3_000L),
            ),
            tombstones = tombstones.list(),
        )
        assertEquals(listOf("a"), plan.pullUpdated)
        assertEquals(listOf("geloescht"), plan.deleteLocal)
        assertTrue(plan.pushNew.isEmpty() && plan.pushUpdated.isEmpty())
    }

    @Test
    fun `eine hier geloeschte Tour wird bewusst wiederbelebt`() {
        tombstones.add("a", deletedAt = 10_000L)
        tombstones.add("zukunft", deletedAt = 90_000L)
        restore(buildBackupJson(listOf(ride("a"), ride("zukunft")), null))

        assertEquals(50_000L, storage.loadRide("a")?.updatedAt)
        // Auch bei verstellter Uhr muss die Rueckholung den Tombstone schlagen.
        assertEquals(90_001L, storage.loadRide("zukunft")?.updatedAt)
        val plan = planSync(
            local = storage.listSummaries().summaries.map { it.toLocalRideSummary() },
            remote = listOf(RemoteRideSummary("a", updatedAt = 2_000L)),
            tombstones = tombstones.list(),
        )
        assertEquals(listOf("a"), plan.pushUpdated)
        assertEquals(emptyList<RideTombstone>(), plan.tombstonesAfterSync)
    }

    @Test
    fun `vorhandene Touren bleiben unveraendert`() {
        storage.saveRide(ride("a", updatedAt = 1_500L, name = "Lokal"))
        val result = restore(buildBackupJson(listOf(ride("a"), ride("b"), ride("b")), null), existing = setOf("a"))

        assertEquals("Lokal", storage.loadRide("a")?.name)
        assertEquals(setOf("b"), result.savedIds)
        assertEquals(2, result.alreadyPresent)
        assertNull(result.error)
        assertNotNull(result.data)
    }

    @Test
    fun `Touren mit unbrauchbarer ID kosten die uebrigen nicht`() {
        val bad = listOf("../x", "a/b", " ", "index", "tombstones", "x".repeat(300), "a\u0000b")
        val result = restore(buildBackupJson(listOf(ride("a")) + bad.map { ride(it) } + ride("b"), null))

        assertEquals(setOf("a", "b"), result.savedIds)
        assertEquals(bad.size, result.unreadable)
        assertNull(result.error)
        assertEquals(setOf("a", "b"), storedIds())
    }

    @Test
    fun `scheitert das Speichern, zaehlt nur, was wirklich liegt`() {
        // Ein Verzeichnis am Platz der .tmp-Datei laesst genau diese Tour scheitern.
        File(dir, "r25.json.tmp").mkdirs()
        val result = restore(buildBackupJson((0 until 60).map { ride("r$it") }, null))

        assertTrue(result.saveFailed)
        assertIs<IOException>(result.error)
        assertNull(result.data)
        assertEquals((0 until 25).map { "r$it" }.toSet(), result.savedIds)
        assertEquals(result.savedIds, storedIds())
    }

    @Test
    fun `eine abgeschnittene Datei behaelt die Touren davor`() {
        val text = buildBackupJson(listOf(ride("a"), ride("b")), null)
        val result = restore(text.dropLast(30))

        assertEquals(setOf("a"), result.savedIds)
        assertFalse(result.saveFailed)
        assertNotNull(result.error)
        assertEquals(setOf("a"), storedIds())
    }

    @Test
    fun `Speichermangel beendet den Import, nicht die App`() {
        val head = buildBackupJson(listOf(ride("a")), null).toByteArray()
        val stream = object : InputStream() {
            var position = 0
            override fun read(): Int =
                if (position < 100) head[position++].toInt() and 0xff else throw OutOfMemoryError("Test")
        }
        val result = restorer.restore({ stream }, emptySet(), CoreTextsDe)

        assertIs<OutOfMemoryError>(result.error)
        assertFalse(result.saveFailed)
    }

    @Test
    fun `TombstoneStore update verliert keinen gleichzeitigen Eintrag`() {
        val adder = Thread { repeat(100) { tombstones.add("t$it", deletedAt = 1L) } }
        adder.start()
        repeat(100) { tombstones.update { current -> current } }
        adder.join()
        assertEquals(100, tombstones.list().size)
    }
}

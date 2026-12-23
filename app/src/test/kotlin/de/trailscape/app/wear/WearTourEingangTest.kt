package de.trailscape.app.wear

import de.trailscape.app.data.RideStorage
import de.trailscape.core.Ride
import de.trailscape.core.TrackPoint
import de.trailscape.core.computeStats
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WearTourEingangTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val punkte = listOf(
        TrackPoint(48.77, 9.18, time = 1_700_000_000_000L),
        TrackPoint(48.78, 9.19, time = 1_700_000_300_000L),
    )

    private fun ride(id: String) =
        Ride(id = id, name = "Uhr-Tour", createdAt = 1_700_000_000_000L, stats = computeStats(punkte), points = punkte)

    @Test
    fun neueTourWirdGespeichertUndGemeldet() {
        val storage = RideStorage(File(tmp.root, "rides"))
        val eingang = WearTourEingang()
        assertTrue(eingang.nimmAuf(ride("wear-1"), storage))
        assertEquals("wear-1", storage.loadRide("wear-1")?.id)
        assertEquals(listOf("wear-1"), eingang.savedRides.replayCache)
    }

    @Test
    fun erneuteZustellungMeldetNichts() {
        val storage = RideStorage(File(tmp.root, "rides"))
        WearTourEingang().nimmAuf(ride("wear-1"), storage)
        // Neue Instanz wie nach einem Prozessneustart: Nichts im Replay-Puffer.
        val eingang = WearTourEingang()
        assertFalse(eingang.nimmAuf(ride("wear-1"), storage))
        assertTrue(eingang.savedRides.replayCache.isEmpty())
    }

    @Test
    fun gleichzeitigeZustellungenSpeichernNurEinmal() {
        val storage = RideStorage(File(tmp.root, "rides"))
        val eingang = WearTourEingang()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val neu = pool.invokeAll(List(8) { Callable { eingang.nimmAuf(ride("wear-1"), storage) } })
                .count { it.get() }
            assertEquals(1, neu)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun gescheitertesSpeichernMeldetNichts() {
        val keinVerzeichnis = tmp.newFile("rides")
        val eingang = WearTourEingang()
        try {
            eingang.nimmAuf(ride("wear-1"), RideStorage(keinVerzeichnis))
            fail("Speichern haette scheitern muessen")
        } catch (e: Exception) {
            assertTrue(eingang.savedRides.replayCache.isEmpty())
        }
    }
}

package de.trailscape.wear.record

import de.trailscape.core.TrackPoint
import de.trailscape.core.computeStats
import de.trailscape.core.dekodiereWearRide
import de.trailscape.core.dekodiereWearRideAck
import de.trailscape.core.kodiereWearRide
import de.trailscape.core.kodiereWearRideAck
import de.trailscape.core.wearRideDataPath
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearRideStoreTest {

    @Test
    fun speichertLaedtMarkiertSyncedUndLoeschtStandaloneTouren() {
        val dir = Files.createTempDirectory("wear-ride-store-test").toFile()
        try {
            val store = WearRideStore(dir)
            val ride1 = WearRideStore.baueStandaloneRide(
                startMs = 1_700_000_000_000L,
                laufzeitMs = 1_800_000L,
                healthDistanzKm = 12.4,
                points = listOf(
                    TrackPoint(48.7758, 9.1829, ele = 250.0, time = 1_700_000_000_000L, hr = 135),
                    TrackPoint(48.7858, 9.1929, ele = 285.0, time = 1_700_000_900_000L, hr = 152),
                    TrackPoint(48.7958, 9.2029, ele = 310.0, time = 1_700_001_800_000L, hr = 160),
                ),
                avgHrFallback = 149,
                maxHrFallback = 160,
                namePrefix = "Uhr-Tour",
            )
            assertNotNull(ride1)

            val ride2 = WearRideStore.baueStandaloneRide(
                startMs = 1_700_010_000_000L,
                laufzeitMs = 600_000L,
                healthDistanzKm = 3.5,
                points = emptyList(),
                avgHrFallback = 128,
                maxHrFallback = 140,
                namePrefix = "Uhr-Tour",
            )
            assertNotNull(ride2)

            store.saveRide(ride1!!, synced = false)
            store.saveRide(ride2!!, synced = false)

            // Neueste zuerst in summaries
            assertEquals(listOf(ride2.id, ride1.id), store.summaries.value.map { it.id })
            // Aelteste zuerst in unsyncedRides
            assertEquals(listOf(ride1.id, ride2.id), store.unsyncedRides().map { it.id })

            // Sync-Markierung ueberlebt Neustart
            assertTrue(store.markSynced(ride1.id))
            val neuGeladen = WearRideStore(dir)
            assertEquals(2, neuGeladen.summaries.value.size)
            assertTrue(neuGeladen.summaries.value.first { it.id == ride1.id }.synced)
            assertFalse(neuGeladen.summaries.value.first { it.id == ride2.id }.synced)
            assertEquals(listOf(ride2.id), neuGeladen.unsyncedRides().map { it.id })

            val geladen = neuGeladen.loadRide(ride1.id)
            assertNotNull(geladen)
            assertEquals(3, geladen!!.points.size)
            assertEquals(12.4, geladen.stats.distanceKm, 0.01)

            // Loeschen entfernt Datei und Zusammenfassung
            assertTrue(neuGeladen.deleteRide(ride2.id))
            assertNull(neuGeladen.loadRide(ride2.id))
            assertEquals(1, neuGeladen.summaries.value.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun zuKurzeFahrtWirdNichtAlsStandaloneTourGespeichert() {
        val zuKurz = WearRideStore.baueStandaloneRide(
            startMs = 1_700_000_000_000L,
            laufzeitMs = 5_000L,
            healthDistanzKm = 0.01,
            points = emptyList(),
            avgHrFallback = null,
            maxHrFallback = null,
            namePrefix = "Uhr-Tour",
        )
        assertNull(zuKurz)
    }

    @Test
    fun wearRideSyncProtokollRoundtrip() {
        val ride = WearRideStore.baueStandaloneRide(
            startMs = 1_700_020_000_000L,
            laufzeitMs = 900_000L,
            healthDistanzKm = 6.2,
            points = listOf(
                TrackPoint(48.77, 9.18, ele = 260.0, time = 1_700_020_000_000L, hr = 140),
                TrackPoint(48.78, 9.19, ele = 290.0, time = 1_700_020_900_000L, hr = 155),
            ),
            avgHrFallback = 148,
            maxHrFallback = 155,
            namePrefix = "Watch ride",
        )!!

        val encoded = kodiereWearRide(ride)
        val decoded = dekodiereWearRide(encoded)
        assertEquals(ride.id, decoded.id)
        assertEquals(ride.points.size, decoded.points.size)
        assertEquals(ride.stats.distanceKm, decoded.stats.distanceKm, 0.01)

        val ack = kodiereWearRideAck(ride.id)
        assertEquals(ride.id, dekodiereWearRideAck(ack))
        assertEquals("/trailscape/wear-ride/${ride.id}", wearRideDataPath(ride.id))
    }

    @Test
    fun pfadTraversalIdWirdAbgelehnt() {
        val dir = Files.createTempDirectory("wear-ride-traversal-test").toFile()
        try {
            val store = WearRideStore(dir)
            assertNull(store.loadRide("../secret"))
            assertFalse(store.deleteRide("../secret"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun tour(laufzeitMs: Long, points: List<TrackPoint>) = WearRideStore.baueStandaloneRide(
        startMs = 0L,
        laufzeitMs = laufzeitMs,
        healthDistanzKm = 0.0,
        points = points,
        avgHrFallback = null,
        maxHrFallback = null,
        namePrefix = "Uhr-Tour",
    )!!

    /** 10 min Fahrt, 30 min Pause am selben Ort, 10 min Fahrt. */
    private val mitPause = (0..10).map { TrackPoint(48.0 + it * 0.01, 9.0, time = it * 60_000L) } +
        (10..20).map { TrackPoint(48.0 + it * 0.01, 9.0, time = (it + 30) * 60_000L) }

    @Test
    fun pauseZaehltNichtAlsFahrzeit() {
        val stats = tour(laufzeitMs = 20 * 60_000L, points = mitPause).stats
        assertEquals(20 * 60, stats.durationS)
        assertEquals(20 * 60, stats.movingTimeS)
        assertEquals(computeStats(mitPause).avgSpeedKmh!!, stats.avgSpeedKmh!!, 0.05)
    }

    @Test
    fun schnittBeziehtSichWieAmTelefonAufDieZeitInBewegung() {
        // Dieselbe Fahrt, aber die 30 min Stand wurden nicht als Pause gedrueckt.
        val stats = tour(laufzeitMs = 50 * 60_000L, points = mitPause).stats
        assertEquals(50 * 60, stats.durationS)
        assertEquals(20 * 60, stats.movingTimeS)
        assertEquals(computeStats(mitPause).avgSpeedKmh!!, stats.avgSpeedKmh!!, 0.05)
    }

    @Test
    fun ohneLaufzeitGiltDieSpanneDerPunkte() {
        assertEquals(50 * 60, tour(laufzeitMs = 0L, points = mitPause).stats.durationS)
    }
}

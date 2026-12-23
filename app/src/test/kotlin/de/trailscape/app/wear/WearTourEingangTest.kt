package de.trailscape.app.wear

import de.trailscape.app.data.RideStorage
import de.trailscape.app.data.TombstoneStore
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

    private val storage by lazy { RideStorage(File(tmp.root, "rides")) }
    private val tombstones by lazy { TombstoneStore(File(tmp.root, "rides")) }

    private fun WearTourEingang.nimmAuf(ride: Ride, spuren: Boolean = false) =
        nimmAuf(ride, storage, tombstones) { spuren }

    private fun WearTourEingang.speichereTelefon(ride: Ride, spuren: Boolean = false) =
        speichereTelefonTour(ride, storage, tombstones) { spuren }

    private val punkte = listOf(
        TrackPoint(48.77, 9.18, time = 1_700_000_000_000L),
        TrackPoint(48.78, 9.19, time = 1_700_000_300_000L),
    )

    private fun ride(id: String) =
        Ride(id = id, name = "Uhr-Tour", createdAt = 1_700_000_000_000L, stats = computeStats(punkte), points = punkte)

    @Test
    fun neueTourWirdGespeichertUndGemeldet() {
        val eingang = WearTourEingang()
        assertTrue(eingang.nimmAuf(ride("wear-1")))
        assertEquals("wear-1", storage.loadRide("wear-1")?.id)
        assertEquals(listOf("wear-1"), eingang.savedRides.replayCache)
    }

    @Test
    fun erneuteZustellungMeldetNichts() {
        WearTourEingang().nimmAuf(ride("wear-1"))
        // Neue Instanz wie nach einem Prozessneustart: Nichts im Replay-Puffer.
        val eingang = WearTourEingang()
        assertFalse(eingang.nimmAuf(ride("wear-1")))
        assertTrue(eingang.savedRides.replayCache.isEmpty())
    }

    @Test
    fun gleichzeitigeZustellungenSpeichernNurEinmal() {
        val eingang = WearTourEingang()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val neu = pool.invokeAll(List(8) { Callable { eingang.nimmAuf(ride("wear-1")) } })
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
            eingang.nimmAuf(ride("wear-1"), RideStorage(keinVerzeichnis), tombstones) { false }
            fail("Speichern haette scheitern muessen")
        } catch (e: Exception) {
            assertTrue(eingang.savedRides.replayCache.isEmpty())
        }
    }

    // ------------------------------------------- Fahrt auch vom Telefon aufgezeichnet

    private val t0 = 1_700_000_000_000L

    private fun fahrt(id: String, vonS: Int, bisS: Int, hr: Int? = null): Ride {
        val p = (vonS..bisS step 2).map { TrackPoint(48.0 + it * 5.0e-5, 9.0, time = t0 + it * 1000L, hr = hr) }
        return Ride(id = id, name = id, createdAt = p.first().time!!, stats = computeStats(p), points = p)
    }

    private fun telefon(vonS: Int, bisS: Int) = fahrt("${t0 + vonS * 1000L}-x1", vonS, bisS)

    // updatedAt wie auf der Uhr: Zeitpunkt des Speicherns.
    private fun uhr(vonS: Int, bisS: Int) =
        fahrt("wear-${t0 + vonS * 1000L}", vonS, bisS, hr = 140).copy(updatedAt = t0 + bisS * 1000L + 5_000L)

    private fun ids() = storage.listSummaries().summaries.map { it.id }.toSet()

    @Test
    fun abgedeckteUhrTourWirdVerworfenUndIhrPulsUebernommen() {
        val eingang = WearTourEingang()
        val telefon = telefon(0, 1800)
        eingang.speichereTelefon(telefon)
        assertFalse(eingang.nimmAuf(uhr(300, 1500), spuren = true))
        assertEquals(setOf(telefon.id), ids())
        assertTrue(eingang.savedRides.replayCache.isEmpty())
        assertEquals(1, eingang.bestandGeaendert.replayCache.size)
        assertEquals(140, storage.loadRide(telefon.id)!!.stats.maxHrBpm)
    }

    @Test
    fun verworfeneUhrTourKommtAuchOhneTelefonTourNichtWieder() {
        val telefon = telefon(0, 1800)
        WearTourEingang().speichereTelefon(telefon)
        WearTourEingang().nimmAuf(uhr(300, 1500))
        storage.deleteRide(telefon.id)
        assertFalse(WearTourEingang().nimmAuf(uhr(300, 1500)))
        assertTrue(ids().isEmpty())
    }

    @Test
    fun vollstaendigereUhrTourErsetztDieTelefonTourMitMerkzettel() {
        val eingang = WearTourEingang()
        val telefon = telefon(0, 900)
        val uhr = uhr(0, 1800)
        eingang.speichereTelefon(telefon)
        assertTrue(eingang.nimmAuf(uhr))
        assertEquals(setOf(uhr.id), ids())
        assertEquals(listOf(telefon.id), tombstones.list().map { it.id })
    }

    @Test
    fun bearbeiteteOderHochgeladeneTelefonTourBleibt() {
        val telefon = telefon(0, 900)
        val uhr = uhr(0, 1800)
        storage.saveRide(telefon.copy(name = "Feierabendrunde", updatedAt = t0 + 5_000_000L))
        assertTrue(WearTourEingang().nimmAuf(uhr))
        assertEquals(setOf(telefon.id, uhr.id), ids())

        storage.deleteRide(uhr.id)
        storage.saveRide(telefon)
        assertTrue(WearTourEingang().nimmAuf(uhr, spuren = true))
        assertEquals(setOf(telefon.id, uhr.id), ids())
        assertTrue(tombstones.list().isEmpty())
    }

    @Test
    fun spaeterBeendeteTelefonTourGehtInDerUhrTourAuf() {
        val eingang = WearTourEingang()
        val uhr = uhr(0, 1800)
        eingang.nimmAuf(uhr)
        assertEquals(uhr.id, eingang.speichereTelefon(telefon(0, 900)))
        assertEquals(setOf(uhr.id), ids())
    }

    @Test
    fun spaeterBeendeteVollstaendigereTelefonTourErsetztDieUhrTourEndgueltig() {
        val eingang = WearTourEingang()
        val telefon = telefon(0, 1800)
        eingang.nimmAuf(uhr(0, 900))
        assertEquals(telefon.id, eingang.speichereTelefon(telefon))
        assertEquals(setOf(telefon.id), ids())
        assertEquals(140, storage.loadRide(telefon.id)!!.points.first().hr)
        assertFalse(eingang.nimmAuf(uhr(0, 900)))
        assertEquals(setOf(telefon.id), ids())
    }

    @Test
    fun teilweiseUeberschneidungBehaeltBeideAberNurEineGehtZuStrava() {
        val eingang = WearTourEingang()
        val telefon = telefon(0, 1200)
        val uhr = uhr(600, 1800)
        eingang.speichereTelefon(telefon)
        assertTrue(eingang.nimmAuf(uhr))
        assertEquals(setOf(telefon.id, uhr.id), ids())

        for (reihenfolge in listOf(listOf(telefon.id, uhr.id), listOf(uhr.id, telefon.id))) {
            val hochgeladen = mutableListOf<String>()
            reihenfolge.forEach { eingang.reiheFuerStravaEin(it, storage, hochgeladen::contains, hochgeladen::add) }
            assertEquals(reihenfolge.take(1), hochgeladen)
        }
    }

    @Test
    fun getrennteUndErsetzteTourenBeiStrava() {
        val eingang = WearTourEingang()
        val telefon = telefon(0, 900)
        val uhr = uhr(1200, 1800)
        eingang.speichereTelefon(telefon)
        eingang.nimmAuf(uhr)
        val hochgeladen = mutableListOf<String>()
        listOf(telefon.id, uhr.id, "gibt-es-nicht").forEach {
            eingang.reiheFuerStravaEin(it, storage, hochgeladen::contains, hochgeladen::add)
        }
        assertEquals(listOf(telefon.id, uhr.id), hochgeladen)
    }
}

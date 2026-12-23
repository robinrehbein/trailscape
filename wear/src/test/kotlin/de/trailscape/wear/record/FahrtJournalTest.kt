package de.trailscape.wear.record

import de.trailscape.core.TrackPoint
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FahrtJournalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var verzeichnis: File
    private lateinit var tourenDir: File
    private lateinit var store: WearRideStore

    @Before
    fun vorbereiten() {
        verzeichnis = File(tmp.root, "journal")
        tourenDir = File(tmp.root, "touren")
        store = WearRideStore(tourenDir)
    }

    private fun punkt(i: Int, hr: Int? = 130) =
        TrackPoint(48.0 + i * 0.0001, 9.0, ele = 250.0, time = START + i * 1_000L, hr = hr)

    private fun stand(laufzeitMs: Long, telefon: Boolean = false) = FahrtJournal.Stand(
        laufzeitMs = laufzeitMs,
        distanzM = 1234.5,
        hfSumme = 1300,
        hfAnzahl = 10,
        hfMax = 141,
        telefonDurchgehend = telefon,
    )

    private fun journal(punkte: Int = 20, stand: FahrtJournal.Stand = stand(15_000L)) =
        FahrtJournal(verzeichnis, START).apply {
            oeffne()
            repeat(punkte) { punkt(punkt(it)) }
            schreibe(0L, stand)
        }

    private fun dateien() = verzeichnis.listFiles().orEmpty().toList()

    private fun rette() = FahrtRettung.retteAlle(verzeichnis, store, "Uhr-Tour")

    @Test
    fun rundreiseMitAllenFeldern() {
        journal().gibFrei()
        val fahrt = FahrtJournal.lies(dateien().single())
        assertEquals(START, fahrt.startMs)
        assertEquals((0 until 20).map { punkt(it) }, fahrt.punkte)
        assertEquals(stand(15_000L), fahrt.stand)
    }

    @Test
    fun abgeschnitteneLetzteZeileKostetNurDiese() {
        journal().gibFrei()
        val datei = dateien().single()
        datei.appendText("""{"type":"point","point":{"lat":48.1,"lo""")
        val fahrt = FahrtJournal.lies(datei)
        assertEquals(20, fahrt.punkte.size)
        assertEquals(15_000L, fahrt.stand.laufzeitMs)
    }

    @Test
    fun schreibtGedrosselt() {
        val journal = FahrtJournal(verzeichnis, START).apply { oeffne() }
        var staende = 0
        fun faellig(ms: Long, laufzeitMs: Long) = journal.schreibeWennFaellig(ms) {
            staende++
            stand(laufzeitMs)
        }
        val datei = dateien().single()
        fun groesse() = datei.length()

        journal.schreibe(100_000L, stand(1_000L))
        val vorher = groesse()
        journal.punkt(punkt(0))
        faellig(104_999L, 5_999L)
        assertEquals(vorher, groesse())
        faellig(105_000L, 6_000L)
        val mitPunkt = groesse()
        assertTrue(mitPunkt > vorher)
        // Ohne neue Punkte seltener, in der Pause (Laufzeit steht) gar nicht.
        faellig(111_000L, 12_000L)
        faellig(140_000L, 6_000L)
        assertEquals(mitPunkt, groesse())
        faellig(141_000L, 42_000L)
        assertTrue(groesse() > mitPunkt)
        journal.loesche()
    }

    @Test
    fun rettetVerwaistesJournalGenauEinmal() {
        journal().gibFrei()
        assertEquals(1, rette())
        assertEquals(0, rette())

        val ride = store.unsyncedRides().single()
        assertEquals("wear-$START", ride.id)
        assertEquals(20, ride.points.size)
        assertEquals(15, ride.stats.durationS)
        assertEquals(1.23, ride.stats.distanceKm, 0.001)
        assertEquals(130, ride.stats.avgHrBpm)
        assertEquals(141, ride.stats.maxHrBpm)
        assertTrue(dateien().isEmpty())
    }

    @Test
    fun aktivesJournalBleibtUnangetastet() {
        val journal = journal()
        assertEquals(0, rette())
        assertEquals(1, dateien().size)
        journal.punkt(punkt(20))
        journal.schreibe(1L, stand(16_000L))
        journal.gibFrei()
        assertEquals(1, rette())
        assertEquals(21, store.unsyncedRides().single().points.size)
    }

    @Test
    fun todZwischenSpeichernUndLoeschenErgibtKeineDublette() {
        journal().gibFrei()
        val datei = dateien().single()
        val inhalt = datei.readBytes()
        rette()
        store.markSynced("wear-$START")
        datei.writeBytes(inhalt)

        assertEquals(0, rette())
        assertTrue(dateien().isEmpty())
        assertTrue("Sync-Vermerk bleibt", store.summaries.value.single().synced)
    }

    @Test
    fun gescheitertesSpeichernLaesstDasJournalLiegen() {
        journal().gibFrei()
        // Eine Datei an der Stelle des Verzeichnisses: Speichern unmoeglich.
        tourenDir.deleteRecursively()
        tourenDir.writeText("x")
        assertEquals(0, rette())
        assertEquals(1, dateien().size)

        tourenDir.delete()
        assertEquals(1, rette())
    }

    @Test
    fun fahrtDieDasTelefonHatOderDieLeerIstErgibtKeineTour() {
        journal(stand = stand(15_000L, telefon = true)).gibFrei()
        assertEquals(0, rette())
        FahrtJournal(verzeichnis, START + 1).apply { oeffne() }.gibFrei()
        assertEquals(0, rette())
        assertTrue(dateien().isEmpty())
        assertFalse(store.summaries.value.isNotEmpty())
    }

    private companion object {
        const val START = 1_700_000_000_000L
    }
}

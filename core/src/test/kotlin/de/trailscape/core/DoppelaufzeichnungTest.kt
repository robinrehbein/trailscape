package de.trailscape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DoppelaufzeichnungTest {

    private val t0 = 1_700_000_000_000L

    /** Punkt der Strecke nach [s] Sekunden bei rund 20 km/h; [seitlichM] verschiebt ihn quer dazu. */
    private fun punkt(s: Int, seitlichM: Double = 0.0, hr: Int? = null) = TrackPoint(
        lat = 48.0 + s * 5.5 / 111_195.0,
        lon = 9.0 + seitlichM / 74_400.0,
        time = t0 + s * 1000L,
        hr = hr,
    )

    private fun ride(id: String, punkte: List<TrackPoint>) =
        Ride(id = id, name = id, createdAt = punkte.first().time!!, stats = computeStats(punkte), points = punkte)

    private fun telefon(vonS: Int, bisS: Int, punkte: List<TrackPoint> = (vonS..bisS step 3).map { punkt(it, 8.0) }) =
        ride("${t0 + vonS * 1000L - 2_000L}-ab12", punkte)

    private fun uhr(vonS: Int, bisS: Int, punkte: List<TrackPoint> = (vonS..bisS).map { punkt(it) }) =
        ride("wear-${t0 + vonS * 1000L}", punkte)

    private fun ersetzt(neu: Ride, vorhanden: Ride, unangetastet: Boolean = true): List<Ride> =
        assertIs<Doppelabgleich.NeueSpeichern>(gleicheDoppelaufzeichnungAb(neu, listOf(vorhanden)) { unangetastet }).ersetzt

    private fun verworfenWegen(neu: Ride, vorhanden: Ride): Ride =
        assertIs<Doppelabgleich.NeueVerwerfen>(gleicheDoppelaufzeichnungAb(neu, listOf(vorhanden)) { false }).abgedecktVon

    @Test
    fun `Telefon deckt Uhr ab - in beiden Reihenfolgen bleibt das Telefon`() {
        val telefon = telefon(0, 3600)
        val uhr = uhr(600, 3000)
        assertEquals(telefon, verworfenWegen(neu = uhr, vorhanden = telefon))
        assertEquals(listOf(uhr), ersetzt(neu = telefon, vorhanden = uhr))
    }

    @Test
    fun `Uhr deckt Telefon ab - in beiden Reihenfolgen bleibt die Uhr`() {
        val telefon = telefon(0, 1800)
        val uhr = uhr(0, 3600)
        assertEquals(listOf(telefon), ersetzt(neu = uhr, vorhanden = telefon))
        assertEquals(uhr, verworfenWegen(neu = telefon, vorhanden = uhr))
    }

    @Test
    fun `decken sich beide, bleibt die vorhandene`() {
        val telefon = telefon(0, 3600)
        val uhr = uhr(0, 3600)
        assertEquals(telefon, verworfenWegen(neu = uhr, vorhanden = telefon))
        assertEquals(uhr, verworfenWegen(neu = telefon, vorhanden = uhr))
    }

    @Test
    fun `teilweise Ueberschneidung behaelt beide`() {
        val telefon = telefon(0, 2400)
        val uhr = uhr(1200, 3600)
        assertTrue(ersetzt(uhr, telefon).isEmpty())
        assertTrue(ersetzt(telefon, uhr).isEmpty())
        assertTrue(ueberschneidenSich(uhr, telefon))
    }

    @Test
    fun `ohne Ueberschneidung bleiben beide`() {
        val telefon = telefon(0, 1200)
        val uhr = uhr(1500, 3600)
        assertTrue(ersetzt(uhr, telefon).isEmpty())
        assertFalse(ueberschneidenSich(uhr, telefon))
    }

    @Test
    fun `gleiche Strecke eine Stunde spaeter ist eine andere Fahrt`() {
        val telefon = telefon(0, 1200)
        val spaeter = uhr(0, 1200, (0..1200).map { punkt(it).copy(time = t0 + 3_600_000L + it * 1000L) })
        assertTrue(ersetzt(spaeter, telefon).isEmpty())
    }

    @Test
    fun `angetastete Tour wird nie ersetzt`() {
        assertTrue(ersetzt(uhr(0, 3600), telefon(0, 1800), unangetastet = false).isEmpty())
    }

    @Test
    fun `Loch in Fahrt deckt nichts ab, Loch im Stand schon`() {
        val mitLoch = telefon(0, 3600, ((0..1200 step 3) + (1800..3600 step 3)).map { punkt(it) })
        assertFalse(deckt(mitLoch, uhr(0, 3600)))

        // Zehn Minuten Stand: Das Telefon schweigt, die Uhr misst weiter.
        fun ort(s: Int) = punkt(minOf(s, 1200) + maxOf(0, s - 1800)).copy(time = t0 + s * 1000L)
        val telefon = telefon(0, 3600, ((0..1200 step 3) + (1800..3600 step 3)).map(::ort))
        assertTrue(deckt(telefon, uhr(0, 3600, (0..3600).map(::ort))))
    }

    @Test
    fun `Umweg im Loch des Telefons geht nicht verloren`() {
        // Das Telefon springt 220 m geradeaus, die Uhr faehrt dabei 100 m zur Seite.
        val telefon = telefon(0, 1200, ((0..600 step 3) + (640..1200 step 3)).map { punkt(it) })
        val uhr = uhr(0, 1200, (0..1200).map { punkt(it, if (it in 610..630) 100.0 else 0.0) })
        assertFalse(deckt(telefon, uhr))
    }

    @Test
    fun `einzelner Ausreisser und Stand nach dem Ende stoeren nicht`() {
        val uhr = uhr(0, 1200, (0..1200).map { punkt(it, if (it == 500) 150.0 else 0.0) })
        // Die Statistik enthielte den Zacken; hier geht es nur um die Punkte.
        assertTrue(deckt(telefon(0, 1200), uhr.copy(stats = computeStats(uhr(0, 1200).points))))

        val steht = uhr(0, 1200, (0..1800).map { punkt(minOf(it, 1200)).copy(time = t0 + it * 1000L) })
        assertTrue(deckt(telefon(0, 1200), steht))
        assertFalse(deckt(telefon(0, 1200), uhr(0, 1230)))
    }

    @Test
    fun `deutlich mehr Distanz oder fehlende Zeitstempel gelten nicht als abgedeckt`() {
        val telefon = telefon(0, 3600)
        val uhr = uhr(0, 3600)
        assertFalse(deckt(telefon, uhr.copy(stats = uhr.stats.copy(distanceKm = uhr.stats.distanceKm + 3.0))))
        assertFalse(deckt(telefon, uhr.copy(points = uhr.points.map { it.copy(time = null) })))
        assertFalse(deckt(telefon, uhr.copy(points = emptyList())))
    }

    @Test
    fun `Leistung und Trittfrequenz des Telefons gehen nicht verloren`() {
        val telefon = telefon(0, 1800)
        val uhr = uhr(0, 3600)
        assertTrue(deckt(uhr, telefon))
        assertFalse(deckt(uhr, telefon.copy(points = telefon.points.map { it.copy(power = 180) })))
        assertFalse(deckt(uhr, telefon.copy(points = telefon.points.map { it.copy(cad = 85) })))
    }

    @Test
    fun `nur Aufzeichnungen dieses Paars werden verglichen`() {
        val telefon = telefon(0, 3600)
        val uhr = uhr(0, 3600)
        assertTrue(sindUhrUndTelefon(uhr, telefon))
        val fremde = listOf(
            // GPX-/FIT-Import: Importzeit ohne Suffix; Health; Planung; Indoor; ID nachtraeglich vergeben.
            telefon.copy(id = "$t0"),
            telefon.copy(id = "health-abc"),
            telefon.copy(planned = true),
            telefon.copy(indoor = true),
            telefon.copy(id = "${t0 + 3_600_000L}-ab12"),
            uhr.copy(id = "wear-1"),
        )
        for (fremd in fremde) {
            assertFalse(sindUhrUndTelefon(uhr, fremd), fremd.id)
            assertTrue(ersetzt(uhr, fremd).isEmpty())
        }
    }

    @Test
    fun `Puls der entfallenden Tour wird nachgetragen, vorhandener bleibt`() {
        val telefon = telefon(0, 600).let { t -> t.copy(points = t.points.mapIndexed { i, p -> if (i == 0) p.copy(hr = 90) else p }) }
        val uhr = uhr(0, 300, (0..300).map { punkt(it, hr = 140) })
        val ergaenzt = assertNotNull(ergaenzePuls(telefon, uhr))
        assertEquals(90, ergaenzt.points.first().hr)
        assertEquals(140, ergaenzt.points.first { it.time == t0 + 300_000L }.hr)
        assertNull(ergaenzt.points.last().hr)
        assertEquals(140, ergaenzt.stats.maxHrBpm)
        assertNull(ergaenzePuls(telefon, uhr(0, 300)))
    }
}

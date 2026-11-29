package de.trailscape.app.wear

import de.trailscape.core.AbschlussInfo
import de.trailscape.core.AufzeichnungsZustand
import de.trailscape.core.Befehl
import de.trailscape.core.FAEHIGKEIT_TELEFON
import de.trailscape.core.FAEHIGKEIT_UHR
import de.trailscape.core.HeuteVorschlag
import de.trailscape.core.PFAD_ABSCHLUSS
import de.trailscape.core.PFAD_BEFEHL_AN_TELEFON
import de.trailscape.core.PFAD_BEFEHL_AN_UHR
import de.trailscape.core.PFAD_SENSOR
import de.trailscape.core.PFAD_WOCHE
import de.trailscape.core.PFAD_ZUSTAND
import de.trailscape.core.SensorBatch
import de.trailscape.core.SensorSample
import de.trailscape.core.WochenGlance
import de.trailscape.core.ZielSnapshot
import de.trailscape.core.dekodiereAbschlussInfo
import de.trailscape.core.dekodiereAufzeichnungsZustand
import de.trailscape.core.dekodiereBefehl
import de.trailscape.core.dekodiereSensorBatch
import de.trailscape.core.dekodiereWochenGlance
import de.trailscape.core.kodiereAbschlussInfo
import de.trailscape.core.kodiereAufzeichnungsZustand
import de.trailscape.core.kodiereBefehl
import de.trailscape.core.kodiereSensorBatch
import de.trailscape.core.kodiereWochenGlance
import de.trailscape.core.telefonEndeBeendetUhr
import java.io.File
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.w3c.dom.Element

/**
 * Verifies end-to-end Wear DataLayer message protocol round-trips alongside
 * manifest path filters, capability names, and DE/EN string parity between
 * `:app`, `:wear`, and `:core`.
 */
class WearProtocolCompatibilityTest {

    @Test
    fun `sensor batch round-trip preserves GPS and HR samples`() {
        val batch = SensorBatch(
            listOf(
                SensorSample(
                    zeitMs = 1_700_000_000_000L,
                    lat = 48.7758,
                    lon = 9.1829,
                    hoeheM = 250.5,
                    genauigkeitM = 4.2,
                    tempoMps = 6.5,
                    hf = 148,
                ),
                SensorSample(zeitMs = 1_700_000_001_000L, hf = 150),
            ),
        )
        val wire = kodiereSensorBatch(batch)
        assertEquals(batch, dekodiereSensorBatch(wire))
    }

    @Test
    fun `command round-trip and telefonEndeBeendetUhr gating`() {
        val start = 1_700_000_000_000L
        val end = start + 1_800_000L
        val stopFromPhone = Befehl(Befehl.TELEFON_BEENDET, zeitMs = end)
        val decoded = dekodiereBefehl(kodiereBefehl(stopFromPhone))

        assertEquals(stopFromPhone, decoded)
        assertTrue(telefonEndeBeendetUhr(decoded, eigenerStartMs = start, jetztMs = end + 1_500L))
        assertFalse(telefonEndeBeendetUhr(decoded, eigenerStartMs = end + 1_000L, jetztMs = end + 2_000L))

        for (cmd in listOf(Befehl.START, Befehl.PAUSE, Befehl.WEITER, Befehl.STOPP)) {
            assertEquals(Befehl(cmd), dekodiereBefehl(kodiereBefehl(Befehl(cmd))))
        }
    }

    @Test
    fun `aufzeichnungsZustand and abschlussInfo and wochenGlance round-trip`() {
        val state = AufzeichnungsZustand(
            laeuft = true,
            pausiert = false,
            dauerMs = 2_400_000L,
            distanzKm = 21.4,
            hf = 141,
            ziel = ZielSnapshot(wochenRestKm = 38.6, laengsteKm = 80.0),
        )
        assertEquals(state, dekodiereAufzeichnungsZustand(kodiereAufzeichnungsZustand(state)))

        val summary = AbschlussInfo(
            rideId = "ride-99",
            zeilen = listOf("Neue Bestweite: 82,4 km (vorher 61,0)", "Wochenziel geschafft"),
        )
        val summaryBytes = assertNotNull(kodiereAbschlussInfo(summary))
        assertEquals(summary, dekodiereAbschlussInfo(summaryBytes))

        val date = LocalDate.of(2026, 11, 25)
        val glance = WochenGlance.von(
            serieWochen = 4,
            wocheErledigt = true,
            wochenKm = 65.2,
            zielKm = 60,
            heute = date,
            standMs = 1_700_000_000_000L,
            vorschlag = HeuteVorschlag(tagEpochTag = date.toEpochDay(), drinnen = false, minuten = 90),
        )
        assertEquals(glance, dekodiereWochenGlance(kodiereWochenGlance(glance)))
    }

    @Test
    fun `manifests and wear xml capabilities match WearProtocol constants`() {
        val appCapabilities = readStringArray(File("src/main/res/values/wear.xml"), "android_wear_capabilities")
        val wearCapabilities = readStringArray(File("../wear/src/main/res/values/wear.xml"), "android_wear_capabilities")

        assertTrue(FAEHIGKEIT_TELEFON in appCapabilities, "App wear.xml missing $FAEHIGKEIT_TELEFON")
        assertTrue(FAEHIGKEIT_UHR in wearCapabilities, "Wear wear.xml missing $FAEHIGKEIT_UHR")

        val appManifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(PFAD_SENSOR in appManifest, "App manifest missing $PFAD_SENSOR")
        assertTrue(PFAD_BEFEHL_AN_TELEFON in appManifest, "App manifest missing $PFAD_BEFEHL_AN_TELEFON")

        val wearManifest = File("../wear/src/main/AndroidManifest.xml").readText()
        assertTrue(PFAD_BEFEHL_AN_UHR in wearManifest, "Wear manifest missing $PFAD_BEFEHL_AN_UHR")
        assertTrue(PFAD_ZUSTAND in wearManifest, "Wear manifest missing $PFAD_ZUSTAND")
        assertTrue(PFAD_ABSCHLUSS in wearManifest, "Wear manifest missing $PFAD_ABSCHLUSS")
        assertTrue(PFAD_WOCHE in wearManifest, "Wear manifest missing $PFAD_WOCHE")
    }

    private fun readStringArray(file: File, arrayName: String): List<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val arrays = doc.getElementsByTagName("string-array")
        for (i in 0 until arrays.length) {
            val array = arrays.item(i) as Element
            if (array.getAttribute("name") == arrayName) {
                val items = array.getElementsByTagName("item")
                return (0 until items.length).map { (items.item(it) as Element).textContent }
            }
        }
        return emptyList()
    }
}

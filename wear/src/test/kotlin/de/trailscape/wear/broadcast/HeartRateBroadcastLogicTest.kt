package de.trailscape.wear.broadcast

import de.trailscape.core.BleUuids
import de.trailscape.core.kodierePulsMessung
import de.trailscape.core.parsePulsMessung
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartRateBroadcastLogicTest {

    @Test
    fun gueltigerPulsWirdStabilGesendetUndUnplausibleWerteWerdenIgnoriert() {
        val filter = HeartRateSignalFilter()
        filter.starte(1_000L)

        // Unplausible Werte werden ignoriert
        filter.onMesswert(bpm = 10, kontakt = true, jetztMs = 1_500L)
        filter.onMesswert(bpm = 290, kontakt = true, jetztMs = 2_000L)
        val nochLeer = filter.bewerte(2_000L)
        assertNull(nochLeer.bpm)
        assertNull(nochLeer.bleBpm)
        assertFalse(nochLeer.veraltet)

        // Gueltiger Wert wird sofort uebernommen
        filter.onMesswert(bpm = 148, kontakt = true, jetztMs = 2_500L)
        val aktiv = filter.bewerte(3_000L)
        assertEquals(148, aktiv.bpm)
        assertEquals(148, aktiv.bleBpm)
        assertEquals(true, aktiv.kontakt)
        assertEquals(true, aktiv.bleKontakt)
        assertFalse(aktiv.veraltet)
        assertFalse(aktiv.fallbackAnfordern)
        assertFalse(aktiv.neustartAnfordern)
    }

    @Test
    fun kurzerKontaktverlustPuffertOhneNullBpmDropoutAnZwift() {
        val filter = HeartRateSignalFilter()
        filter.starte(0L)
        filter.onMesswert(bpm = 162, kontakt = true, jetztMs = 1_000L)

        // Sensor meldet kurz UNRELIABLE/NO_CONTACT (z. B. Schweiss/Wiegetritt)
        filter.onMesswert(bpm = null, kontakt = false, jetztMs = 2_000L)
        val nach2s = filter.bewerte(4_000L)
        assertEquals(162, nach2s.bpm)
        assertEquals(162, nach2s.bleBpm)
        assertEquals(true, nach2s.bleKontakt)

        // Nach 4s echtem Kontaktverlust wird 0 bpm + kein Kontakt gemeldet
        val nach4s = filter.bewerte(6_000L)
        assertNull(nach4s.bpm)
        assertEquals(false, nach4s.kontakt)
        assertEquals(0, nach4s.bleBpm)
        assertEquals(false, nach4s.bleKontakt)

        // Erholung bei neuem gueltigen Messwert
        filter.onMesswert(bpm = 165, kontakt = true, jetztMs = 7_000L)
        val erholt = filter.bewerte(7_000L)
        assertEquals(165, erholt.bpm)
        assertEquals(165, erholt.bleBpm)
        assertEquals(true, erholt.kontakt)
    }

    @Test
    fun eingefrorenerSensorWirdNachStaleSchwelleErkanntUndMitCooldownNeuGestartet() {
        val filter = HeartRateSignalFilter()
        filter.starte(0L)
        filter.onMesswert(bpm = 135, kontakt = true, jetztMs = 1_000L)

        // Nach 14s noch frisch
        val frisch = filter.bewerte(15_000L)
        assertEquals(135, frisch.bpm)
        assertFalse(frisch.veraltet)
        assertFalse(frisch.neustartAnfordern)

        // Nach 15s veraltet -> 0 bpm an Zwift + Neustart anfordern
        val veraltet1 = filter.bewerte(16_000L)
        assertNull(veraltet1.bpm)
        assertEquals(0, veraltet1.bleBpm)
        assertEquals(false, veraltet1.bleKontakt)
        assertTrue(veraltet1.veraltet)
        assertTrue(veraltet1.neustartAnfordern)

        // Innerhalb des Cooldowns kein sofortiger zweiter Neustart
        val veraltet2 = filter.bewerte(20_000L)
        assertTrue(veraltet2.veraltet)
        assertFalse(veraltet2.neustartAnfordern)

        // Nach Ablauf des Cooldowns (15s) wieder erlaubt
        val veraltet3 = filter.bewerte(31_000L)
        assertTrue(veraltet3.veraltet)
        assertTrue(veraltet3.neustartAnfordern)
    }

    @Test
    fun stummerSensorLoestNachZehnSekundenGenauEinmalMeasureClientFallbackAus() {
        val filter = HeartRateSignalFilter()
        filter.starte(1_000L)

        assertFalse(filter.bewerte(10_999L).fallbackAnfordern)
        assertTrue(filter.bewerte(11_000L).fallbackAnfordern)
        // Nur einmal ausloesen
        assertFalse(filter.bewerte(12_000L).fallbackAnfordern)
    }

    @Test
    fun gattReadOffsetSlicingUndBatteryEncodingSindStandardkonform() {
        val payload = "Trailscape".toByteArray()
        assertArrayEquals(payload, BleGattHelpers.sliceForReadOffset(payload, 0))
        assertArrayEquals("scape".toByteArray(), BleGattHelpers.sliceForReadOffset(payload, 5))
        assertArrayEquals(ByteArray(0), BleGattHelpers.sliceForReadOffset(payload, payload.size))
        assertNull(BleGattHelpers.sliceForReadOffset(payload, -1))
        assertNull(BleGattHelpers.sliceForReadOffset(payload, payload.size + 1))

        assertArrayEquals(byteArrayOf(0), BleGattHelpers.kodiereAkkustand(-10))
        assertArrayEquals(byteArrayOf(73), BleGattHelpers.kodiereAkkustand(73))
        assertArrayEquals(byteArrayOf(100), BleGattHelpers.kodiereAkkustand(150))
    }

    @Test
    fun advertisingRegelnUnterstuetzenSchnellesZwiftPairingUndZweitgeraet() {
        assertTrue(BleGattHelpers.sollWerben(0))
        assertTrue(BleGattHelpers.sollWerben(1))
        assertFalse(BleGattHelpers.sollWerben(2))

        assertTrue(BleGattHelpers.nutzeSchnellesAdvertising(0))
        assertFalse(BleGattHelpers.nutzeSchnellesAdvertising(1))
    }

    @Test
    fun bleStandardUuidsUndPulsKodierungRoundtrip() {
        assertEquals("0000180d-0000-1000-8000-00805f9b34fb", BleUuids.DIENST_HERZFREQUENZ)
        assertEquals("0000180f-0000-1000-8000-00805f9b34fb", BleUuids.DIENST_AKKU)
        assertEquals("0000180a-0000-1000-8000-00805f9b34fb", BleUuids.DIENST_GERAETE_INFO)
        assertEquals("00002a19-0000-1000-8000-00805f9b34fb", BleUuids.AKKUSTAND)
        assertEquals("00002a29-0000-1000-8000-00805f9b34fb", BleUuids.HERSTELLER_NAME)

        val encoded = kodierePulsMessung(bpm = 172, sensorKontakt = true)
        val parsed = parsePulsMessung(encoded)
        assertEquals(172, parsed?.bpm)
        assertEquals(true, parsed?.sensorKontakt)
    }
}

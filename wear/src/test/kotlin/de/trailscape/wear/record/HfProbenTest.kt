package de.trailscape.wear.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HfProbenTest {

    @Test
    fun jederPunktEinesBuendelsBekommtSeinenPuls() {
        val proben = HfProben()
        for (s in 0..60) proben.merke(s * 1000L, 100 + s)
        assertEquals(100, proben.naechste(0L))
        assertEquals(130, proben.naechste(30_400L))
        assertEquals(131, proben.naechste(30_600L))
        assertEquals(160, proben.naechste(60_000L))
    }

    @Test
    fun zuWeitEntferntOderLeerErgibtNull() {
        val proben = HfProben()
        assertNull(proben.naechste(0L))
        proben.merke(10_000L, 120)
        assertEquals(120, proben.naechste(15_000L))
        assertEquals(120, proben.naechste(5_000L))
        assertNull(proben.naechste(15_001L))
        assertNull(proben.naechste(4_999L))
    }

    @Test
    fun unsortierteProbenWerdenEinsortiert() {
        val proben = HfProben()
        proben.merke(3_000L, 103)
        proben.merke(1_000L, 101)
        proben.merke(2_000L, 102)
        assertEquals(101, proben.naechste(1_000L))
        assertEquals(102, proben.naechste(2_000L))
    }

    @Test
    fun speicherIstBegrenztUndBehaeltDieJuengsten() {
        val proben = HfProben(maxAnzahl = 10)
        for (s in 0 until 100) proben.merke(s * 1000L, 100)
        assertEquals(10, proben.anzahl)
        assertNull(proben.naechste(50_000L))
        assertEquals(100, proben.naechste(99_000L))
    }
}

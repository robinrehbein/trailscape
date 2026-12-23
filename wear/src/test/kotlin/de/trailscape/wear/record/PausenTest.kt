package de.trailscape.wear.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PausenTest {

    @Test
    fun verspaetetGelieferterPunktVonVorDerPauseZaehlt() {
        val pausen = Pausen().beginne(10_000L)
        assertFalse(pausen.enthaelt(9_999L))
        assertTrue(pausen.enthaelt(10_000L))
        assertTrue(pausen.enthaelt(60_000L))
    }

    @Test
    fun punktAusDerPauseBleibtAuchNachDemFortsetzenDraussen() {
        val pausen = Pausen().beginne(10_000L).beende(20_000L).beginne(30_000L).beende(31_000L)
        assertFalse(pausen.enthaelt(9_999L))
        assertTrue(pausen.enthaelt(15_000L))
        assertFalse(pausen.enthaelt(20_000L))
        assertTrue(pausen.enthaelt(30_500L))
        assertFalse(pausen.enthaelt(40_000L))
    }

    @Test
    fun dauerZaehltBeendeteUndLaufendePause() {
        val pausen = Pausen().beginne(10_000L).beende(20_000L)
        assertEquals(10_000L, pausen.dauerBis(25_000L))
        assertEquals(15_000L, pausen.beginne(30_000L).dauerBis(35_000L))
        assertEquals(0L, Pausen().dauerBis(5_000L))
    }

    @Test
    fun doppeltesBeginnenOderBeendenAendertNichts() {
        assertEquals(Pausen().beginne(1_000L), Pausen().beginne(1_000L).beginne(2_000L))
        assertEquals(Pausen(), Pausen().beende(2_000L))
    }
}

package de.trailscape.wear.record

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelefonPraesenzTest {

    /** Kontakte alle 5 s, dabei 7 m/s Fahrt. */
    private fun TelefonPraesenz.fahrt(vonS: Int, bisS: Int): TelefonPraesenz =
        (vonS..bisS step 5).fold(this) { p, s -> p.kontakt(s * 1000L, s * 7.0) }

    private fun TelefonPraesenz.durchgehend(s: Int) = durchgehendBis(s * 1000L, s * 7.0)

    @Test
    fun durchgehenderKontaktMachtDieEigeneAufzeichnungEntbehrlich() {
        assertTrue(TelefonPraesenz(0L).fahrt(3, 600).durchgehend(610))
    }

    @Test
    fun ohneOderMitNurEinemKontaktWirdGespeichert() {
        assertFalse(TelefonPraesenz(0L).durchgehend(10))
        assertFalse(TelefonPraesenz(0L).kontakt(5_000L, 35.0).durchgehend(3_600))
    }

    @Test
    fun lueckeAmAnfangInDerMitteUndAmEnde() {
        assertFalse(TelefonPraesenz(0L).fahrt(35, 600).durchgehend(600))
        assertFalse(TelefonPraesenz(0L).fahrt(5, 100).fahrt(140, 600).durchgehend(600))
        assertFalse(TelefonPraesenz(0L).fahrt(5, 600).durchgehend(640))
    }

    @Test
    fun genauAnDerSchwelleIstNochKeineLuecke() {
        val p = TelefonPraesenz(0L).kontakt(0L, 0.0)
        assertTrue(p.durchgehendBis(TelefonPraesenz.MAX_LUECKE_MS, 1_000.0))
        assertFalse(p.durchgehendBis(TelefonPraesenz.MAX_LUECKE_MS + 1, 1_000.0))
    }

    @Test
    fun stilleImStandZaehltErstSpaet() {
        val p = TelefonPraesenz(0L).kontakt(1_000L, 0.0)
        assertTrue(p.durchgehendBis(200_000L, 5.0))
        assertFalse(p.durchgehendBis(1_000L + TelefonPraesenz.MAX_LUECKE_IM_STAND_MS + 1, 5.0))
    }

    @Test
    fun vorDemErstenKontaktGiltAuchImStandDieKurzeSchwelle() {
        assertFalse(TelefonPraesenz(0L).kontakt(40_000L, 0.0).durchgehendBis(41_000L, 0.0))
    }

    @Test
    fun stilleInDerPauseZaehltNichtDanachSchon() {
        val pausiert = TelefonPraesenz(0L).fahrt(5, 60).pause(62_000L, 430.0)
        assertTrue(pausiert.durchgehendBis(4_000_000L, 430.0))
        val weiter = pausiert.weiter(4_000_000L, 430.0)
        assertTrue(weiter.kontakt(4_002_000L, 440.0).durchgehendBis(4_005_000L, 460.0))
        assertFalse(weiter.durchgehendBis(4_040_000L, 800.0))
    }

    @Test
    fun lueckeVorDerPauseBleibtBestehen() {
        val p = TelefonPraesenz(0L).fahrt(5, 60).pause(120_000L, 840.0)
        assertFalse(p.durchgehendBis(130_000L, 840.0))
        assertFalse(p.weiter(200_000L, 840.0).kontakt(201_000L, 845.0).durchgehendBis(202_000L, 850.0))
    }
}

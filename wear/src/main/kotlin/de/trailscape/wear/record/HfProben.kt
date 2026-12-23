package de.trailscape.wear.record

/**
 * Die juengsten Pulsproben mit Messzeitpunkt, um jedem Trackpunkt den zu
 * SEINER Zeit gemessenen Puls zu geben.
 *
 * Bei dunklem Display liefert Health Services gebuendelt: Ein `ExerciseUpdate`
 * enthaelt dann viele Positionen und viele Pulswerte auf einmal. Mit nur dem
 * letzten Puls bekaeme jede Position des Buendels denselben Wert. Puls und
 * Position tragen beide `timeDurationFromBoot` und werden mit demselben
 * Bezugspunkt umgerechnet, ihre Zeiten sind also direkt vergleichbar.
 *
 * Nicht threadsicher; der Aufrufer sperrt.
 */
internal class HfProben(private val maxAnzahl: Int = MAX_ANZAHL) {

    private class Probe(val zeitMs: Long, val bpm: Int)

    /** Aufsteigend nach Zeit. */
    private val proben = ArrayDeque<Probe>()

    val anzahl: Int get() = proben.size

    fun merke(zeitMs: Long, bpm: Int) {
        // Proben kommen fast immer in Reihenfolge an; der Weg vom Ende her
        // kostet dann keinen Schritt.
        var stelle = proben.size
        while (stelle > 0 && proben[stelle - 1].zeitMs > zeitMs) stelle--
        proben.add(stelle, Probe(zeitMs, bpm))
        while (proben.size > maxAnzahl) proben.removeFirst()
    }

    /** Der zeitlich naechste Puls, hoechstens [MAX_ABSTAND_MS] entfernt, sonst `null`. */
    fun naechste(zeitMs: Long): Int? {
        val treffer = proben.binarySearchBy(zeitMs) { it.zeitMs }
        if (treffer >= 0) return proben[treffer].bpm
        val danach = -treffer - 1
        return listOfNotNull(proben.getOrNull(danach - 1), proben.getOrNull(danach))
            .minByOrNull { kotlin.math.abs(it.zeitMs - zeitMs) }
            ?.takeIf { kotlin.math.abs(it.zeitMs - zeitMs) <= MAX_ABSTAND_MS }
            ?.bpm
    }

    fun leere() = proben.clear()

    companion object {
        /** Rund eine halbe Stunde bei einer Probe pro Sekunde, weit mehr als ein Buendel. */
        const val MAX_ANZAHL = 1_800
        const val MAX_ABSTAND_MS = 5_000L
    }
}

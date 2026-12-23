package de.trailscape.wear.record

/**
 * Ob das Telefon eine Fahrt der Uhr **durchgehend** mitaufgezeichnet hat —
 * nur dann darf die Uhr ihre eigene Aufzeichnung verwerfen. Im Zweifel wird
 * gespeichert: Eine doppelte Tour laesst sich loeschen, eine verlorene nicht
 * zurueckholen.
 *
 * Rein und unveraenderlich. Alle Zeiten sind `SystemClock.elapsedRealtime()`
 * (die Wanduhr kann waehrend der Fahrt gestellt werden), alle Strecken die von
 * der Uhr selbst gemessenen.
 *
 * ## Woher die Schwellen kommen
 * Massgeblich ist, wann ein lebendes Telefon wirklich sendet
 * (`RecordingService` der App):
 *  * **In Fahrt** alle 5 s (`NOTIFICATION_INTERVAL_MS`). [MAX_LUECKE_MS] sind
 *    sechs ausgefallene Meldungen in Folge.
 *  * **Im Stand** (Ampel, Auto-Pause) schweigt es bei dunklem Bildschirm: Ohne
 *    Bewegung kommen keine GNSS-Meldungen, der Sekundentakt steht im
 *    CPU-Suspend, und nur der Wachhund-Alarm meldet sich alle drei Minuten.
 *    Stille zaehlt dort erst nach [MAX_LUECKE_IM_STAND_MS] (zwei Alarme plus
 *    Aufschub) — solange die Uhr keine [MAX_LUECKE_STRECKE_M] misst, entgeht
 *    dem Telefon auch keine Strecke.
 *  * **In einer manuellen Pause** ruht sogar der Alarm. Die Messung ruht mit
 *    und beginnt beim Fortsetzen neu.
 *
 * Bis zum ersten Kontakt gilt immer die kurze Schwelle: Vorher gibt es keinen
 * Hinweis, dass ueberhaupt ein Telefon aufzeichnet.
 */
internal data class TelefonPraesenz(
    /** Letzter Kontakt bzw. Beginn des laufenden Abschnitts. */
    private val bezugMs: Long,
    private val bezugStreckeM: Double = 0.0,
    private val gesehen: Boolean = false,
    private val lueckeGefunden: Boolean = false,
    private val pausiert: Boolean = false,
) {
    /** Das Telefon hat gemeldet, dass es gerade aufzeichnet. */
    fun kontakt(jetztMs: Long, streckeM: Double): TelefonPraesenz = copy(
        bezugMs = jetztMs,
        bezugStreckeM = streckeM,
        gesehen = true,
        lueckeGefunden = hatLuecke(jetztMs, streckeM),
    )

    fun pause(jetztMs: Long, streckeM: Double): TelefonPraesenz =
        copy(lueckeGefunden = hatLuecke(jetztMs, streckeM), pausiert = true)

    fun weiter(jetztMs: Long, streckeM: Double): TelefonPraesenz =
        copy(bezugMs = jetztMs, bezugStreckeM = streckeM, pausiert = false)

    /** Die Entscheidung zum Zeitpunkt [jetztMs] (Ende der Fahrt oder Zwischenstand fuers Journal). */
    fun durchgehendBis(jetztMs: Long, streckeM: Double): Boolean = gesehen && !hatLuecke(jetztMs, streckeM)

    private fun hatLuecke(jetztMs: Long, streckeM: Double): Boolean {
        if (lueckeGefunden) return true
        if (pausiert) return false
        val stilleMs = jetztMs - bezugMs
        val imStand = gesehen && streckeM - bezugStreckeM < MAX_LUECKE_STRECKE_M
        return stilleMs > if (imStand) MAX_LUECKE_IM_STAND_MS else MAX_LUECKE_MS
    }

    companion object {
        const val MAX_LUECKE_MS = 30_000L
        const val MAX_LUECKE_IM_STAND_MS = 7 * 60_000L

        /** Reicht fuer das Anfahren, bis das Telefon seinen ersten neuen Punkt meldet. */
        const val MAX_LUECKE_STRECKE_M = 200.0
    }
}

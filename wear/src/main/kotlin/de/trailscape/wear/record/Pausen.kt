package de.trailscape.wear.record

/**
 * Die Pausen einer Aufzeichnung als Zeitfenster.
 *
 * Health Services liefert gebuendelt: Punkte von **vor** der Pause kommen erst
 * an, wenn schon pausiert ist, und Punkte aus der Pause womoeglich erst nach
 * dem Fortsetzen. Ob ein Punkt zaehlt, entscheidet deshalb seine Messzeit und
 * nicht der Zustand bei seiner Ankunft.
 *
 * Rein und unveraenderlich; alle Zeiten auf derselben Achse
 * (`SystemClock.elapsedRealtime()`, wie `timeDurationFromBoot`).
 */
internal data class Pausen(
    private val beendete: List<LongRange> = emptyList(),
    private val seitMs: Long? = null,
) {
    val laeuft: Boolean get() = seitMs != null

    fun beginne(jetztMs: Long): Pausen = if (laeuft) this else copy(seitMs = jetztMs)

    fun beende(jetztMs: Long): Pausen =
        if (seitMs == null) this else Pausen(beendete + listOf(seitMs until jetztMs))

    /** Ob [zeitMs] in einer Pause liegt; Beginn eingeschlossen, Ende nicht. */
    fun enthaelt(zeitMs: Long): Boolean =
        (seitMs != null && zeitMs >= seitMs) || beendete.any { zeitMs in it }

    /** Gesamte Pausenzeit bis [jetztMs], die laufende Pause eingeschlossen. */
    fun dauerBis(jetztMs: Long): Long =
        beendete.sumOf { it.last + 1 - it.first } + (seitMs?.let { (jetztMs - it).coerceAtLeast(0L) } ?: 0L)
}

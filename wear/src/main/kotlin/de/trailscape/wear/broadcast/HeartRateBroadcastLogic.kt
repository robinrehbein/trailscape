package de.trailscape.wear.broadcast

/**
 * Reine, plattformunabhaengige Signal- und BLE-Broadcast-Logik fuer das
 * Herzfrequenz-Streaming an Zwift / Radcomputer.
 *
 * Bewusst ohne Android-Framework-Abhaengigkeiten, damit alle zeitkritischen
 * Schutzmechanismen (Kontakt-Karenzzeit, Stale-Erkennung, Watchdog-Fallback,
 * GATT-Read-Slicing, Multi-Client-Advertising) vollstaendig in JVM-Unit-Tests
 * geprueft werden koennen.
 */
internal class HeartRateSignalFilter(
    private val kontaktVerlustKarenzMs: Long = KONTAKT_VERLUST_KARENZ_MS,
    private val staleSchwelleMs: Long = STALE_SCHWELLE_MS,
    private val initialFallbackMs: Long = INITIAL_FALLBACK_MS,
    private val neustartCooldownMs: Long = SENSOR_NEUSTART_COOLDOWN_MS,
) {
    /** Ergebnis einer 1-Hz-Auswertung fuer UI, BLE-Versand und Sensor-Recovery. */
    data class Auswertung(
        /** Anzuzeigender / zu sendender Puls oder `null`, wenn noch kein gueltiger Wert vorliegt. */
        val bpm: Int?,
        /** `true` = stabiler Kontakt, `false` = sicher kein Kontakt / veraltet, `null` = noch unklar. */
        val kontakt: Boolean?,
        /** Was ueber BLE `0x2A37` gesendet werden soll (`null` = noch nichts senden). */
        val bleBpm: Int?,
        /** Kontakt-Flag fuer das BLE-Paket (`0x2A37`). */
        val bleKontakt: Boolean?,
        /** `true`, wenn der Sensor seit > [staleSchwelleMs] keinen frischen Wert mehr geliefert hat. */
        val veraltet: Boolean,
        /** `true`, wenn nach [initialFallbackMs] noch nie ein Wert kam -> MeasureClient-Fallback versuchen. */
        val fallbackAnfordern: Boolean,
        /** `true`, wenn der Sensor wegen Stale-Zustand neu registriert werden sollte. */
        val neustartAnfordern: Boolean,
    )

    private var startZeitMs: Long = 0L
    private var letzterGueltigerBpm: Int? = null
    private var letzteGueltigeMessungMs: Long = 0L
    private var ersterKontaktVerlustMs: Long? = null
    private var hatJeMesswertGeliefert: Boolean = false
    private var fallbackBereitsAngefordert: Boolean = false
    private var letzterNeustartMs: Long? = null

    fun starte(jetztMs: Long) {
        startZeitMs = jetztMs
        letzterGueltigerBpm = null
        letzteGueltigeMessungMs = 0L
        ersterKontaktVerlustMs = null
        hatJeMesswertGeliefert = false
        fallbackBereitsAngefordert = false
        letzterNeustartMs = null
    }

    /** Verarbeitet ein eingehendes Sensor-Ereignis (aus `TYPE_HEART_RATE` oder `MeasureClient`). */
    fun onMesswert(bpm: Int?, kontakt: Boolean?, jetztMs: Long) {
        if (bpm != null && bpm in GUELTIGER_PULSBEREICH && kontakt != false) {
            letzterGueltigerBpm = bpm
            letzteGueltigeMessungMs = jetztMs
            ersterKontaktVerlustMs = null
            hatJeMesswertGeliefert = true
            return
        }
        if (kontakt == false) {
            if (ersterKontaktVerlustMs == null) {
                ersterKontaktVerlustMs = jetztMs
            }
        }
    }

    /** Bewertet im 1-Sekunden-Takt, was an UI und Zwift ausgegeben wird. */
    fun bewerte(jetztMs: Long): Auswertung {
        val kontaktVerlustSeit = ersterKontaktVerlustMs
        val harterKontaktVerlust = kontaktVerlustSeit != null &&
            (jetztMs - kontaktVerlustSeit) >= kontaktVerlustKarenzMs

        if (harterKontaktVerlust) {
            return Auswertung(
                bpm = null,
                kontakt = false,
                bleBpm = 0,
                bleKontakt = false,
                veraltet = false,
                fallbackAnfordern = false,
                neustartAnfordern = false,
            )
        }

        val letzterBpm = letzterGueltigerBpm
        if (letzterBpm != null) {
            val alterMs = (jetztMs - letzteGueltigeMessungMs).coerceAtLeast(0L)
            if (alterMs >= staleSchwelleMs) {
                val darfNeuStarten = letzterNeustartMs?.let { (jetztMs - it) >= neustartCooldownMs } ?: true
                if (darfNeuStarten) {
                    letzterNeustartMs = jetztMs
                }
                return Auswertung(
                    bpm = null,
                    kontakt = false,
                    bleBpm = 0,
                    bleKontakt = false,
                    veraltet = true,
                    fallbackAnfordern = false,
                    neustartAnfordern = darfNeuStarten,
                )
            }
            return Auswertung(
                bpm = letzterBpm,
                kontakt = true,
                bleBpm = letzterBpm,
                bleKontakt = true,
                veraltet = false,
                fallbackAnfordern = false,
                neustartAnfordern = false,
            )
        }

        // Noch kein einziger gueltiger Messwert seit Start.
        val laufzeitMs = (jetztMs - startZeitMs).coerceAtLeast(0L)
        val sollFallback = !hatJeMesswertGeliefert &&
            !fallbackBereitsAngefordert &&
            laufzeitMs >= initialFallbackMs
        if (sollFallback) {
            fallbackBereitsAngefordert = true
        }
        return Auswertung(
            bpm = null,
            kontakt = null,
            bleBpm = null,
            bleKontakt = null,
            veraltet = false,
            fallbackAnfordern = sollFallback,
            neustartAnfordern = false,
        )
    }

    companion object {
        val GUELTIGER_PULSBEREICH = 25..250
        const val KONTAKT_VERLUST_KARENZ_MS = 4_000L
        const val STALE_SCHWELLE_MS = 15_000L
        const val INITIAL_FALLBACK_MS = 10_000L
        const val SENSOR_NEUSTART_COOLDOWN_MS = 15_000L
    }
}

/**
 * Hilfsfunktionen fuer standardkonforme BLE-GATT-Antworten und Advertising-Regeln.
 */
internal object BleGattHelpers {
    /** Maximal zwei parallele HR-Abonnenten (z. B. Tablet mit Zwift + Radcomputer). */
    const val MAX_HR_ABONNENTEN = 2

    /**
     * Schneidet eine GATT-Read-Nutzlast fuer das angeforderte [offset] zu.
     * Liefert `null`, wenn [offset] ausserhalb `0..payload.size` liegt
     * (GATT-Fehler `GATT_INVALID_OFFSET`).
     */
    fun sliceForReadOffset(payload: ByteArray, offset: Int): ByteArray? {
        if (offset < 0 || offset > payload.size) return null
        if (offset == 0) return payload
        if (offset == payload.size) return ByteArray(0)
        return payload.copyOfRange(offset, payload.size)
    }

    /** Begrenzt den Akkustand fuer den BLE Battery Service (`0x2A19`) auf `0..100`. */
    fun kodiereAkkustand(prozent: Int): ByteArray =
        byteArrayOf(prozent.coerceIn(0, 100).toByte())

    /**
     * Ob das BLE-Advertising aktiv sein soll.
     * Solange weniger als [maxAbonnenten] echte HR-Empfaenger abonniert haben,
     * bleibt die Uhr fuer Zwift auffindbar — unabhaengig davon, ob das
     * gekoppelte Smartphone per Wear-OS-GATT-Link verbunden ist.
     */
    fun sollWerben(hrAbonnentenAnzahl: Int, maxAbonnenten: Int = MAX_HR_ABONNENTEN): Boolean =
        hrAbonnentenAnzahl < maxAbonnenten

    /**
     * Schnelles Advertising (`LOW_LATENCY`, 100 ms), solange noch kein
     * HR-Empfaenger verbunden ist, damit Zwift die Uhr sofort im
     * Pairing-Dialog findet. Sobald mindestens ein Empfaenger laeuft,
     * schont `BALANCED` den Akku.
     */
    fun nutzeSchnellesAdvertising(hrAbonnentenAnzahl: Int): Boolean =
        hrAbonnentenAnzahl == 0
}

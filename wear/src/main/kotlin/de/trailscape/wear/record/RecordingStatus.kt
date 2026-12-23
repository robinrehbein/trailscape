package de.trailscape.wear.record

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.health.services.client.HealthServices
import de.trailscape.core.AbschlussInfo
import de.trailscape.core.AufzeichnungsZustand
import de.trailscape.core.Befehl
import de.trailscape.core.ZielSnapshot
import de.trailscape.core.eigenerPulsZaehlt
import de.trailscape.core.telefonEndeBeendetUhr
import de.trailscape.wear.R
import de.trailscape.wear.exercise.FaehigkeitsBericht
import de.trailscape.wear.exercise.ermittleFaehigkeiten
import de.trailscape.wear.localized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Beobachtbarer Aufzeichnungszustand — die Bruecke zwischen [RecordingService]
 * und der Compose-Oberflaeche, im Aufbau bewusst wie
 * `de.trailscape.app.record.RecordingRepository` auf der Telefon-Seite.
 *
 * Wie dort gilt: Diese Flows sind ein Spiegel fuer die Anzeige, nicht die
 * Quelle der Wahrheit — die ist [RecordingService]s laufende Health-Services-
 * Uebung. Stirbt der Prozess, verschwinden diese Flows; die naechste
 * `MainActivity` sieht wieder [Phase.UNBEKANNT], bis der Dienst (falls er
 * noch laeuft) sich neu meldet.
 *
 * ## Zwei Herkuenfte fuer dieselben Zahlen
 * [laufzeitMs]/[distanzKm]/[letzteHfBpm] werden sowohl vom lokalen
 * [RecordingService] (eigene Health-Services-Messung) als auch — ueber
 * [wendeTelefonZustandAn] — vom Telefon befuellt, sobald dessen periodischer
 * [AufzeichnungsZustand] eintrifft. Letzterer gewinnt bei jedem Empfang
 * einfach durch spaeteres Schreiben: Das Telefon kennt die ueber
 * `LocationFusion` aus BEIDEN Quellen (Telefon + Uhr) verschmolzene Strecke,
 * die lokale Uhr-Zahl ist nur die eigene Naeherung dafuer, wie gut sie gerade
 * ohne Telefon-Echo waere. Bei guter Verbindung ueberschreibt das Telefon die
 * Uhr-Zahl praktisch sofort wieder; bei einem Funkloch bleibt die letzte
 * lokale Messung stehen — in beiden Faellen zeigt die Uhr die beste gerade
 * verfuegbare Zahl, ohne dass die Anzeige zwischen zwei Werten "springt".
 *
 * Beim Puls reicht "spaeteres Schreiben gewinnt" nicht: Die Uhr misst etwa
 * jede Sekunde, das Telefon meldet (bei Brustgurt: den Gurtwert) nur alle
 * ~5 s. Deshalb merkt sich [wendeTelefonZustandAn] den Empfangszeitpunkt,
 * und [setzeHf] ueberschreibt nur, solange kein frischer Telefonwert
 * vorliegt (Fenster siehe `eigenerPulsZaehlt` in `:core`).
 *
 * ## Gestartet von der Uhr ODER vom Telefon
 * Diese Symmetrie ist Absicht: [start]/[pausieren]/[fortsetzen]/[stop]
 * (lokale UI-Aktion) und [wendeFerncodeAn] (vom Telefon ueber
 * `CommandListenerService` weitergereichter Befehl) fuehren am Ende auf
 * DIESELBEN zwei privaten Hilfsfunktionen — der [RecordingService] weiss beim
 * Verarbeiten nicht mehr, wer ihn ausgeloest hat, und muss es auch nicht.
 * Das Melden an das Telefon (`PFAD_BEFEHL_AN_TELEFON`) uebernimmt NICHT diese
 * Klasse, sondern der [RecordingService] selbst bei jedem tatsaechlich
 * vollzogenen Zustandswechsel (siehe dortiger Klassen-KDoc) — so wird immer
 * gemeldet, was wirklich passiert ist, nicht was nur beabsichtigt war.
 */
object RecordingStatus {

    /** Grober Ablauf der Aufzeichnung, danach richtet sich die Oberflaeche. */
    enum class Phase {
        /** Faehigkeiten noch nicht abgefragt. */
        UNBEKANNT,

        /** Faehigkeiten stehen fest, es kann losgehen. */
        BEREIT,

        /** `prepareExerciseAsync` laeuft — GPS und HF waermen vor. */
        VORBEREITEN,

        LAEUFT,
        PAUSIERT,
        BEENDET,
        FEHLER,
    }

    private val _phase = MutableStateFlow(Phase.UNBEKANNT)
    private val _bericht = MutableStateFlow<FaehigkeitsBericht?>(null)
    private val _laufzeitMs = MutableStateFlow(0L)
    private val _distanzKm = MutableStateFlow(0.0)
    private val _tempoKmh = MutableStateFlow<Double?>(null)
    private val _letzteHfBpm = MutableStateFlow<Int?>(null)
    private val _hoehenmeterM = MutableStateFlow(0)
    private val _fehler = MutableStateFlow<String?>(null)
    private val _abschlussZeilen = MutableStateFlow<List<String>>(emptyList())
    private val _lokaleZusammenfassung = MutableStateFlow<WatchRideSummary?>(null)
    private val _zielSnapshot = MutableStateFlow<ZielSnapshot?>(null)

    /** Nur waehrend einer laufenden Uebung gesetzt; Zugriff unter [praesenzSperre]. */
    private var telefonPraesenz: TelefonPraesenz? = null
    private val praesenzSperre = Any()

    /** Von der Uhr selbst gemessene Strecke — [distanzKm] ueberschreibt das Telefon. */
    @Volatile
    private var eigeneDistanzM = 0.0

    /**
     * Wanduhr-Start (ms seit Epoch) der zuletzt begonnenen Aufzeichnung, `null`
     * = noch keine in diesem Prozess. Nur Bezug fuer ein Ende vom Telefon
     * (siehe [wendeFerncodeAn]); ob sie noch laeuft, sagt [phase].
     */
    @Volatile
    private var laufenderStartMs: Long? = null

    /** `elapsedRealtime` des letzten Pulswerts vom Telefon, `null` = noch keiner (siehe Klassen-KDoc). */
    @Volatile
    private var hfVomTelefonMs: Long? = null

    val phase: StateFlow<Phase> = _phase.asStateFlow()
    val bericht: StateFlow<FaehigkeitsBericht?> = _bericht.asStateFlow()

    /**
     * Chronometer in ms.
     *
     * Lokal bewusst NICHT aus dem `ExerciseUpdate` abgeleitet: Dessen aktive
     * Dauer steht still, sobald Health Services bei dunklem Display batcht.
     * Ein eigener Sekundentakt (siehe [RecordingService.starteChronometer])
     * laeuft weiter; der Telefon-Zustand (siehe Klassen-KDoc) synchronisiert
     * ihn periodisch nach.
     */
    val laufzeitMs: StateFlow<Long> = _laufzeitMs.asStateFlow()

    val distanzKm: StateFlow<Double> = _distanzKm.asStateFlow()
    val tempoKmh: StateFlow<Double?> = _tempoKmh.asStateFlow()
    val letzteHfBpm: StateFlow<Int?> = _letzteHfBpm.asStateFlow()
    val hoehenmeterM: StateFlow<Int> = _hoehenmeterM.asStateFlow()

    /** Kurzer Fehlertext fuer den Startbildschirm (fehlende Faehigkeiten, gescheiterte Vorbereitung). */
    val fehler: StateFlow<String?> = _fehler.asStateFlow()

    val abschlussZeilen: StateFlow<List<String>> = _abschlussZeilen.asStateFlow()

    /** Lokal auf der Uhr gespeicherte Zusammenfassung einer eigenstaendigen Fahrt (ohne Handy). */
    val lokaleZusammenfassung: StateFlow<WatchRideSummary?> = _lokaleZusammenfassung.asStateFlow()

    /**
     * Ob das Telefon die laufende Fahrt bis jetzt OHNE Luecke mitaufgezeichnet
     * hat (Regeln siehe [TelefonPraesenz]). Nur dann ist die eigene
     * Aufzeichnung der Uhr entbehrlich.
     */
    internal fun telefonDurchgehendDabei(): Boolean = synchronized(praesenzSperre) {
        telefonPraesenz?.durchgehendBis(SystemClock.elapsedRealtime(), eigeneDistanzM) ?: false
    }

    /**
     * Wochenziel-Rest und weiteste Tour zum Start der Tour, wie sie das
     * Telefon im [AufzeichnungsZustand] mitschickt (nur Zahlen). Daraus und aus
     * [distanzKm] bildet das Live-Bild die Zielzeile in der Sprache der Uhr
     * (`zielZeile` in `:core`). `null` ohne Telefon-Zustand oder mit einem
     * Telefon, das die Felder nicht kennt — dann keine Zeile. Nur im Speicher.
     */
    val zielSnapshot: StateFlow<ZielSnapshot?> = _zielSnapshot.asStateFlow()

    /**
     * Fragt die Geraetefaehigkeiten ab, ohne etwas zu starten — damit der
     * Startbildschirm weiss, ob Radfahren ueberhaupt aufgezeichnet werden kann,
     * bevor die Fahrerin den Start-Knopf antippt.
     */
    suspend fun ladeFaehigkeiten(context: Context) {
        try {
            val client = HealthServices.getClient(context.applicationContext).exerciseClient
            _bericht.value = ermittleFaehigkeiten(client)
            if (_phase.value == Phase.UNBEKANNT || _phase.value == Phase.FEHLER) {
                _fehler.value = null
                _phase.value = Phase.BEREIT
            }
        } catch (e: Exception) {
            _fehler.value = context.localized().getString(
                R.string.wear_error_capabilities,
                e.message ?: e::class.java.simpleName,
            )
            _phase.value = Phase.FEHLER
        }
    }

    // --- Lokale UI-Aktionen (Start-/Live-Bildschirm) --------------------------

    fun start(context: Context) = starteLokal(context)
    fun pausieren(context: Context) = sendeKommandoLokal(context, RecordingService.ACTION_PAUSE)
    fun fortsetzen(context: Context) = sendeKommandoLokal(context, RecordingService.ACTION_RESUME)
    fun stop(context: Context) = sendeKommandoLokal(context, RecordingService.ACTION_STOP)

    /** Verlaesst den [Phase.BEENDET]/[Phase.FEHLER]-Bildschirm zurueck zum Start. */
    fun zurueckZumStart() {
        if (_phase.value == Phase.BEENDET || _phase.value == Phase.FEHLER) {
            zuruecksetzen()
            _phase.value = Phase.BEREIT
        }
    }

    // --- Vom Telefon ausgeloest (ueber CommandListenerService) ----------------

    /**
     * Setzt einen vom Telefon empfangenen [Befehl] genauso um, wie es ein Tipp
     * auf den entsprechenden Knopf dieser Uhr getan haette (siehe Klassen-KDoc).
     */
    internal fun wendeFerncodeAn(context: Context, befehl: Befehl) {
        when (befehl.cmd) {
            Befehl.START -> {
                if (_phase.value != Phase.VORBEREITEN &&
                    _phase.value != Phase.LAEUFT &&
                    _phase.value != Phase.PAUSIERT
                ) {
                    starteLokal(context)
                }
            }

            Befehl.PAUSE -> {
                if (_phase.value == Phase.LAEUFT) {
                    sendeKommandoLokal(context, RecordingService.ACTION_PAUSE)
                }
            }

            Befehl.WEITER -> {
                if (_phase.value == Phase.PAUSIERT) {
                    sendeKommandoLokal(context, RecordingService.ACTION_RESUME)
                }
            }

            Befehl.STOPP -> {
                if (_phase.value == Phase.VORBEREITEN ||
                    _phase.value == Phase.LAEUFT ||
                    _phase.value == Phase.PAUSIERT
                ) {
                    sendeKommandoLokal(context, RecordingService.ACTION_STOP)
                }
            }

            // Tour am Telefon regulaer beendet: Ob das diese Aufzeichnung
            // betrifft, entscheidet `telefonEndeBeendetUhr` (`:core`, dort die
            // Gruende). Dann derselbe Weg wie der eigene Stopp-Knopf, nur ohne
            // Rueckmeldung ans Telefon (siehe ACTION_STOP_VOM_TELEFON).
            Befehl.TELEFON_BEENDET -> {
                val eigenerStart = laufenderStartMs.takeIf {
                    _phase.value == Phase.LAEUFT || _phase.value == Phase.PAUSIERT
                }
                if (telefonEndeBeendetUhr(befehl, eigenerStart, System.currentTimeMillis())) {
                    sendeKommandoLokal(context, RecordingService.ACTION_STOP_VOM_TELEFON)
                }
            }

            // Unbekannter Wert (z. B. von einer neueren `:app`-Version):
            // ignorieren statt zu werfen. Ein Steuerkanal, der bei jedem
            // unbekannten Befehl abstuerzt, ist fragiler als einer, der ihn
            // folgenlos verwirft.
            else -> Unit
        }
    }

    /** Uebernimmt Dauer/Distanz/HF aus dem periodischen Telefon-Zustand (siehe Klassen-KDoc). */
    internal fun wendeTelefonZustandAn(zustand: AufzeichnungsZustand) {
        if (!zustand.laeuft) return
        if (_phase.value == Phase.BEENDET || _phase.value == Phase.FEHLER) return
        aenderePraesenz { it.kontakt(SystemClock.elapsedRealtime(), eigeneDistanzM) }
        if (zustand.dauerMs >= 0L) _laufzeitMs.value = zustand.dauerMs
        if (zustand.distanzKm.isFinite() && zustand.distanzKm >= 0.0) {
            _distanzKm.value = zustand.distanzKm
        }
        // Jeder Zustand bringt den ganzen Snapshot mit (oder keinen): Der
        // letzte gilt, auch ein fehlender.
        _zielSnapshot.value = zustand.ziel
        zustand.hf?.takeIf { it in 20..260 }?.let {
            _letzteHfBpm.value = it
            hfVomTelefonMs = SystemClock.elapsedRealtime()
        }
    }

    /** Uebernimmt die Zeilen „was die Tour gebracht hat" vom Telefon (siehe [abschlussZeilen]). */
    internal fun wendeAbschlussAn(info: AbschlussInfo) {
        _abschlussZeilen.value = info.zeilen
    }

    private fun starteLokal(context: Context) {
        val app = context.applicationContext
        try {
            ContextCompat.startForegroundService(
                app,
                Intent(app, RecordingService::class.java)
                    .setAction(RecordingService.ACTION_START),
            )
        } catch (_: Exception) {
            _fehler.value = app.localized().getString(R.string.wear_error_foreground_service)
            _phase.value = Phase.FEHLER
        }
    }

    private fun sendeKommandoLokal(context: Context, aktion: String) {
        val app = context.applicationContext
        runCatching {
            app.startService(
                Intent(app, RecordingService::class.java).setAction(aktion),
            )
        }
    }

    // --- Nur der Service schreibt. ---------------------------------------------

    internal fun setzePhase(phase: Phase) {
        _phase.value = phase
    }

    internal fun setzeStart(startMs: Long) {
        laufenderStartMs = startMs
    }

    /** Die Uebung laeuft: Ab jetzt muss sich das Telefon regelmaessig melden. */
    internal fun beginnePraesenz() = synchronized(praesenzSperre) {
        telefonPraesenz = TelefonPraesenz(SystemClock.elapsedRealtime(), eigeneDistanzM)
    }

    internal fun pausierePraesenz() = aenderePraesenz { it.pause(SystemClock.elapsedRealtime(), eigeneDistanzM) }

    internal fun setzePraesenzFort() = aenderePraesenz { it.weiter(SystemClock.elapsedRealtime(), eigeneDistanzM) }

    private inline fun aenderePraesenz(aenderung: (TelefonPraesenz) -> TelefonPraesenz) =
        synchronized(praesenzSperre) { telefonPraesenz = telefonPraesenz?.let(aenderung) }

    internal fun setzeBericht(bericht: FaehigkeitsBericht) {
        _bericht.value = bericht
    }

    internal fun setzeLaufzeit(ms: Long) {
        _laufzeitMs.value = ms
    }

    /** Eigene Messung der Uhr. */
    internal fun setzeDistanz(km: Double) {
        eigeneDistanzM = km * 1000.0
        _distanzKm.value = km
    }

    internal fun setzeTempo(kmh: Double?) {
        _tempoKmh.value = kmh
    }

    /** Eigene Pulsprobe der Uhr — gilt nur, solange kein frischer Telefonwert vorliegt. */
    internal fun setzeHf(bpm: Int?) {
        if (!eigenerPulsZaehlt(SystemClock.elapsedRealtime(), hfVomTelefonMs)) return
        _letzteHfBpm.value = bpm
    }

    internal fun setzeHoehenmeter(meter: Int) {
        _hoehenmeterM.value = meter.coerceAtLeast(0)
    }

    internal fun setzeLokaleZusammenfassung(summary: WatchRideSummary?) {
        _lokaleZusammenfassung.value = summary
    }

    internal fun setzeFehler(text: String?) {
        _fehler.value = text
    }

    /** Setzt die Messwerte zurueck, damit ein zweiter Versuch sauber beginnt. */
    internal fun zuruecksetzen() {
        _laufzeitMs.value = 0L
        _distanzKm.value = 0.0
        _tempoKmh.value = null
        _letzteHfBpm.value = null
        _hoehenmeterM.value = 0
        hfVomTelefonMs = null
        synchronized(praesenzSperre) { telefonPraesenz = null }
        eigeneDistanzM = 0.0
        _fehler.value = null
        _abschlussZeilen.value = emptyList()
        _lokaleZusammenfassung.value = null
        _zielSnapshot.value = null
    }
}

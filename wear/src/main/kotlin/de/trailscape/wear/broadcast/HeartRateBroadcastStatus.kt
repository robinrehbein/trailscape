package de.trailscape.wear.broadcast

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import de.trailscape.wear.R
import de.trailscape.wear.localized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Beobachtbarer Zustand des eigenstaendigen BLE-Puls-Senders.
 *
 * Bewusst vollstaendig von `RecordingStatus` und `PhoneLink` getrennt: Der
 * Sender braucht weder Telefonverbindung noch GPS-Aufzeichnung und laesst sich
 * bei Bedarf direkt in eine eigene Wear-App auslagern.
 */
object HeartRateBroadcastStatus {

    /** Lebenszyklus des BLE-Puls-Senders fuer die Oberflaeche. */
    enum class Phase {
        INAKTIV,
        STARTET,
        WARTET,
        VERBUNDEN,
        FEHLER,
    }

    private val _phase = MutableStateFlow(Phase.INAKTIV)
    private val _aktuelleHfBpm = MutableStateFlow<Int?>(null)
    private val _sensorKontakt = MutableStateFlow<Boolean?>(null)
    private val _sensorVeraltet = MutableStateFlow(false)
    private val _verbundeneGeraeteAnzahl = MutableStateFlow(0)
    private val _verbundenesGeraetName = MutableStateFlow<String?>(null)
    private val _eigenerGeraeteName = MutableStateFlow<String?>(null)
    private val _dauerSekunden = MutableStateFlow(0L)
    private val _akkuProzent = MutableStateFlow<Int?>(null)
    private val _fehler = MutableStateFlow<String?>(null)

    val phase: StateFlow<Phase> = _phase.asStateFlow()
    val aktuelleHfBpm: StateFlow<Int?> = _aktuelleHfBpm.asStateFlow()
    val sensorKontakt: StateFlow<Boolean?> = _sensorKontakt.asStateFlow()
    val sensorVeraltet: StateFlow<Boolean> = _sensorVeraltet.asStateFlow()
    val verbundeneGeraeteAnzahl: StateFlow<Int> = _verbundeneGeraeteAnzahl.asStateFlow()
    val verbundenesGeraetName: StateFlow<String?> = _verbundenesGeraetName.asStateFlow()
    val eigenerGeraeteName: StateFlow<String?> = _eigenerGeraeteName.asStateFlow()
    val dauerSekunden: StateFlow<Long> = _dauerSekunden.asStateFlow()
    val akkuProzent: StateFlow<Int?> = _akkuProzent.asStateFlow()
    val fehler: StateFlow<String?> = _fehler.asStateFlow()

    /** Startet den Vordergrunddienst fuer das BLE-Pulssenden. */
    fun start(context: Context) {
        if (_phase.value == Phase.STARTET ||
            _phase.value == Phase.WARTET ||
            _phase.value == Phase.VERBUNDEN
        ) {
            return
        }
        val app = context.applicationContext
        zuruecksetzen()
        _phase.value = Phase.STARTET
        try {
            ContextCompat.startForegroundService(
                app,
                Intent(app, HeartRateBroadcastService::class.java)
                    .setAction(HeartRateBroadcastService.ACTION_START),
            )
        } catch (_: Exception) {
            _fehler.value = app.localized().getString(R.string.wear_hr_error_foreground_service)
            _phase.value = Phase.FEHLER
        }
    }

    /** Beendet den aktiven BLE-Puls-Dienst. */
    fun stop(context: Context) {
        val app = context.applicationContext
        val gesendet = runCatching {
            app.startService(
                Intent(app, HeartRateBroadcastService::class.java)
                    .setAction(HeartRateBroadcastService.ACTION_STOP),
            )
        }.isSuccess
        if (!gesendet) {
            zuruecksetzen()
            _phase.value = Phase.INAKTIV
        }
    }

    /** Kehrt von [Phase.FEHLER] in den Ausgangszustand zurueck. */
    fun zurueckZumStart() {
        if (_phase.value == Phase.FEHLER) {
            zuruecksetzen()
            _phase.value = Phase.INAKTIV
        }
    }

    // --- Nur vom HeartRateBroadcastService beschrieben ------------------------

    internal fun setzePhase(phase: Phase) {
        _phase.value = phase
    }

    internal fun setzeMesswert(bpm: Int?, kontakt: Boolean?, veraltet: Boolean = false) {
        _aktuelleHfBpm.value = bpm
        _sensorKontakt.value = kontakt
        _sensorVeraltet.value = veraltet
    }

    internal fun setzeEigenenNamen(name: String?) {
        _eigenerGeraeteName.value = name?.takeIf { it.isNotBlank() }
    }

    internal fun setzeLaufzeitUndAkku(dauerSekunden: Long, akkuProzent: Int?) {
        _dauerSekunden.value = dauerSekunden.coerceAtLeast(0L)
        _akkuProzent.value = akkuProzent?.coerceIn(0, 100)
    }

    internal fun setzeVerbindung(anzahl: Int, ersterGeraeteName: String?) {
        _verbundeneGeraeteAnzahl.value = anzahl
        _verbundenesGeraetName.value = ersterGeraeteName
        if (_phase.value != Phase.FEHLER && _phase.value != Phase.INAKTIV) {
            _phase.value = if (anzahl > 0) Phase.VERBUNDEN else Phase.WARTET
        }
    }

    internal fun setzeFehler(meldung: String?) {
        _fehler.value = meldung
        if (meldung != null) {
            _phase.value = Phase.FEHLER
        }
    }

    internal fun zuruecksetzen() {
        _aktuelleHfBpm.value = null
        _sensorKontakt.value = null
        _sensorVeraltet.value = false
        _verbundeneGeraeteAnzahl.value = 0
        _verbundenesGeraetName.value = null
        _eigenerGeraeteName.value = null
        _dauerSekunden.value = 0L
        _akkuProzent.value = null
        _fehler.value = null
    }
}

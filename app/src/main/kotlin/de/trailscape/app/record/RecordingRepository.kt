package de.trailscape.app.record

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import de.trailscape.app.R
import de.trailscape.app.i18n.localized
import de.trailscape.core.SensorSample
import de.trailscape.core.TrackPoint
import de.trailscape.core.ZielSnapshot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Beobachtbarer Zustand der laufenden Aufzeichnung — die Bruecke zwischen
 * [RecordingService] und der Compose-Oberflaeche aus Phase 4.
 *
 * Bewusst ein eigenes Singleton und NICHT Teil von
 * [de.trailscape.app.data.AppServices]: Der Zustand gehoert dem Service, nicht
 * dem DI-Graphen. Der Service ist die einzige schreibende Instanz (Methoden
 * mit `internal` + `publish`-Praefix); die UI liest ausschliesslich die
 * [StateFlow]s und schickt Kommandos ueber [start]/[pause]/[resume]/[stop].
 *
 * Wichtig fuer Phase 4: Diese Flows sind ein *Spiegel*, keine Quelle der
 * Wahrheit. Die Wahrheit steht im Journal auf dem Datentraeger (siehe
 * [RecordingJournal]). Nach einem Prozesstod startet der Prozess mit leeren
 * Flows; der Service fuellt sie neu, sobald er sich aus dem Journal
 * wiederhergestellt hat.
 *
 * Beispiel (Phase 4):
 * ```kotlin
 * val recording by RecordingRepository.isRecording.collectAsStateWithLifecycle()
 * val km by RecordingRepository.distanceKm.collectAsStateWithLifecycle()
 * Button(onClick = { RecordingRepository.start(context) }) { ... }
 * ```
 */
object RecordingRepository {

    /**
     * Application-Context, gemerkt beim ersten [start] bzw. von
     * [RecordingService.onCreate]. Damit kommen [pause]/[resume]/[stop] ohne
     * Context aus — praktisch fuer Notification-Actions und ViewModels.
     */
    @Volatile
    private var appContext: Context? = null

    private val _isRecording = MutableStateFlow(false)
    private val _isPaused = MutableStateFlow(false)
    private val _isAutoPaused = MutableStateFlow(false)
    private val _startedAtMs = MutableStateFlow<Long?>(null)
    private val _elapsedMs = MutableStateFlow(0L)
    private val _distanceKm = MutableStateFlow(0.0)
    private val _points = MutableStateFlow<List<TrackPoint>>(emptyList())
    private val _lastPoint = MutableStateFlow<TrackPoint?>(null)
    private val _pointCount = MutableStateFlow(0)
    private val _speedKmh = MutableStateFlow<Double?>(null)
    private val _gpsSilentMinutes = MutableStateFlow<Int?>(null)
    private val _lastError = MutableStateFlow<String?>(null)
    private val _lastFinishedRideId = MutableStateFlow<String?>(null)
    private val _heartRateBpm = MutableStateFlow<Int?>(null)
    private val _watchConnected = MutableStateFlow(false)
    private val _zielSnapshot = MutableStateFlow<ZielSnapshot?>(null)

    /** Schuetzt [isRecording], [startedAtMs] und [zielSnapshot] gemeinsam (siehe [publishZielSnapshot]). */
    private val zielLock = Any()

    /**
     * Sammelstelle fuer Positionsproben einer gekoppelten Uhr, waehrend eine
     * Aufzeichnung laeuft — gesetzt vom [RecordingService] bei Beginn, wieder
     * geloescht beim Ende (siehe [attachWatchSampleSink]/[detachWatchSampleSink]).
     *
     * Warum hier und nicht direkt im Service: [de.trailscape.app.wear.WearListenerService]
     * ist eine von Play Services erzeugte, kurzlebige Service-Instanz ohne
     * Verweis auf den laufenden [RecordingService] — das Repository ist der
     * einzige geteilte Anlaufpunkt zwischen beiden. Der eigentliche
     * Kalman-Zustand (`LocationFusion`) bleibt bewusst im Service: Er ist
     * nicht thread-sicher, und der Service verarbeitet ohnehin alles auf
     * seinem eigenen Aufzeichnungs-Thread (siehe dessen Klassendoc). Diese
     * Variable ist nur der Draht dorthin.
     */
    @Volatile
    private var watchSampleSink: ((SensorSample) -> Unit)? = null

    /** Ob eine Aufzeichnung laeuft — unabhaengig davon, ob sie pausiert ist. */
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    /** Ob die laufende Aufzeichnung pausiert ist. */
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    /**
     * Ob die laufende Pause eine **Auto**-Pause ist (Stillstand erkannt, siehe
     * `AutoPauseLogic`). Immer nur zusammen mit [isPaused] `true`; die UI
     * unterscheidet daran „Pausiert" von „Auto-Pause". Fortgesetzt wird eine
     * Auto-Pause von selbst bei Weiterfahrt — oder jederzeit manuell ueber
     * [resume]/[togglePause].
     */
    val isAutoPaused: StateFlow<Boolean> = _isAutoPaused.asStateFlow()

    /** Startzeitpunkt in ms seit Epoch, `null` wenn nicht aufgezeichnet wird. */
    val startedAtMs: StateFlow<Long?> = _startedAtMs.asStateFlow()

    /**
     * Reine Aufzeichnungsdauer in ms ohne Pausenzeiten
     * (`now - startedAt - pausedMs`, wie `map_screen.dart` es rechnet).
     * Wird vom Service sekuendlich fortgeschrieben.
     */
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    /** Bisher zurueckgelegte Distanz in km (Haversine ueber die angenommenen Punkte). */
    val distanceKm: StateFlow<Double> = _distanceKm.asStateFlow()

    /**
     * Alle bisher angenommenen Punkte — fuer die Live-Linie auf der Karte
     * (entspricht `_livePoints` in `map_screen.dart`).
     */
    val points: StateFlow<List<TrackPoint>> = _points.asStateFlow()

    /** Zuletzt angenommener Punkt (fuer das Nachfuehren der Karte). */
    val lastPoint: StateFlow<TrackPoint?> = _lastPoint.asStateFlow()

    /** Anzahl angenommener Punkte. */
    val pointCount: StateFlow<Int> = _pointCount.asStateFlow()

    /** Aktuelle Geschwindigkeit in km/h, `null` wenn unbekannt. */
    val speedKmh: StateFlow<Double?> = _speedKmh.asStateFlow()

    /**
     * Dauer anhaltender GPS-Stille waehrend laufender (nicht manuell pausierter)
     * Aufzeichnung in ganzen Minuten, `null` solange GPS aktiv ist oder pausiert wurde.
     */
    val gpsSilentMinutes: StateFlow<Int?> = _gpsSilentMinutes.asStateFlow()

    /**
     * Letzte Fehlermeldung in deutscher Sprache (fehlende Berechtigung,
     * abgeschalteter Standortdienst, IO-Fehler). Die UI zeigt sie z. B. als
     * Snackbar und quittiert sie danach mit [clearError].
     */
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /**
     * ID der zuletzt fertig gespeicherten Tour — auch der bei einer
     * Wiederherstellung gespeicherten. Die UI kann darauf hin die Tourenliste
     * neu laden bzw. direkt zur Tour springen. Quittieren mit
     * [clearFinishedRide].
     */
    val lastFinishedRideId: StateFlow<String?> = _lastFinishedRideId.asStateFlow()

    private val _finishedRides = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 8)

    /**
     * Jede fertig gespeicherte Tour als Ereignis — dieselben Meldungen wie
     * [lastFinishedRideId] (Beenden und Wiederherstellung), aber ohne dass ein
     * anderer Sammler sie wegquittieren kann.
     *
     * Warum neben [lastFinishedRideId]: Das ViewModel setzt jenen Wert nach
     * dem Verarbeiten per [clearFinishedRide] zurueck, und ein [StateFlow]
     * verschluckt Zwischenstaende. Ein zweiter Sammler (der Strava-Auto-Upload
     * in `TrailscapeApplication`) koennte eine Tour so verpassen. `replay = 1`,
     * weil dieser Sammler beim App-Start erst anlaeuft, waehrend die
     * Wiederherstellung eines Journals schon melden kann; eine doppelt
     * gesehene Tour faengt der Empfaenger ab.
     */
    val finishedRides: SharedFlow<String> = _finishedRides.asSharedFlow()

    /**
     * Zuletzt von einer gekoppelten Uhr gemeldete Herzfrequenz in Schlaegen
     * pro Minute, oder `null` ohne Uhr bzw. ohne HF-Sensor-Kontakt.
     *
     * Bewusst unabhaengig von [isRecording]: Ein Live-Pulswert ist auch
     * ausserhalb einer Aufzeichnung ein plausibler Anzeigewert, und die Uhr
     * schickt ihre Proben ohnehin nur, waehrend sie selbst gerade aufzeichnet.
     * Wird NICHT automatisch geloescht, wenn [watchConnected] auf `false`
     * faellt — wer einen „live"-Wert braucht (siehe `RideModeScreen`), prueft
     * beide Flows gemeinsam. Geloescht wird er nur beim Start einer neuen
     * Aufzeichnung ([clearHeartRate]).
     */
    val heartRateBpm: StateFlow<Int?> = _heartRateBpm.asStateFlow()

    /**
     * Ob gerade eine Uhr mit der Faehigkeit [de.trailscape.core.FAEHIGKEIT_UHR]
     * erreichbar ist (siehe `de.trailscape.app.wear.WearBridge`). Kein Ersatz
     * fuer eine echte Bluetooth-Statusabfrage — nur so genau, wie es die
     * Capability-API der Data-Layer-Bibliothek hergibt.
     */
    val watchConnected: StateFlow<Boolean> = _watchConnected.asStateFlow()

    /**
     * Wochenziel-Rest und weiteste Tour zum Start der laufenden Aufzeichnung
     * (`zielSnapshot` in `:core`) — daraus und aus [distanceKm] entsteht die
     * Zielzeile („Noch 12 km bis zum Wochenziel") in der Live-Ansicht und auf
     * der Uhr. `null` ohne Aufzeichnung, solange er noch geladen wird, oder
     * wenn es nichts zu zeigen gibt. Geschrieben nur vom [RecordingService].
     */
    val zielSnapshot: StateFlow<ZielSnapshot?> = _zielSnapshot.asStateFlow()

    // ----------------------------------------------------------- Kommandos

    /**
     * Startet die Aufzeichnung. Die Standort- und (ab Android 13)
     * Notification-Berechtigung muss die UI vorher eingeholt haben — der
     * Service prueft nur defensiv und beendet sich mit einer Fehlermeldung in
     * [lastError], wenn sie fehlt.
     */
    fun start(context: Context) {
        appContext = context.applicationContext
        send(context, RecordingService.ACTION_START)
    }

    /** Pausiert die laufende Aufzeichnung (ohne Wirkung, wenn keine laeuft). */
    fun pause() = sendFromStoredContext(RecordingService.ACTION_PAUSE)

    /** Setzt eine pausierte Aufzeichnung fort. */
    fun resume() = sendFromStoredContext(RecordingService.ACTION_RESUME)

    /** Schaltet zwischen Pause und Fortsetzung um (wie der Pause-Knopf in `map_screen.dart`). */
    fun togglePause() {
        if (_isPaused.value) resume() else pause()
    }

    /**
     * Beendet die Aufzeichnung. Der Service schreibt die Tour aus dem Journal
     * ueber `RideStorage` und beendet sich danach selbst; die fertige Tour
     * taucht als [lastFinishedRideId] auf.
     */
    fun stop() = sendFromStoredContext(RecordingService.ACTION_STOP)

    /** Quittiert eine angezeigte Fehlermeldung. */
    fun clearError() {
        _lastError.value = null
    }

    /** Quittiert eine verarbeitete Tour-ID. */
    fun clearFinishedRide() {
        _lastFinishedRideId.value = null
    }

    // -------------------------------------------------- Handy-Bruecke (Uhr)

    /**
     * Nimmt eine von der Uhr gemeldete Sensorprobe entgegen — aufgerufen von
     * `de.trailscape.app.wear.WearListenerService` fuer jede Probe eines
     * empfangenen [de.trailscape.core.SensorBatch].
     *
     * Die Herzfrequenz wird immer uebernommen (siehe [heartRateBpm]); eine
     * mitgelieferte Position wird nur weitergereicht, wenn gerade eine
     * Aufzeichnung laeuft und sie deshalb einen Sink registriert hat (siehe
     * [attachWatchSampleSink]) — ohne laufende Aufzeichnung gibt es nichts,
     * in das eine Position einfliessen koennte.
     */
    fun offerWatchSample(sample: SensorSample) {
        sample.hf?.let { _heartRateBpm.value = it }
        watchSampleSink?.invoke(sample)
    }

    private fun sendFromStoredContext(action: String) {
        val context = appContext ?: return
        send(context, action)
    }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, RecordingService::class.java).setAction(action)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            // Ab Android 12 kann das System den Start eines Vordergrunddienstes
            // aus dem Hintergrund ablehnen (ForegroundServiceStartNotAllowedException).
            // Das darf die App nicht abstuerzen lassen.
            _lastError.value = context.localized().getString(R.string.shell_recording_start_blocked_error)
        }
    }

    // ------------------------------------------------- nur fuer den Service

    internal fun attach(context: Context) {
        appContext = context.applicationContext
    }

    internal fun publishStarted(
        startedAtMs: Long,
        points: List<TrackPoint>,
        paused: Boolean,
        autoPaused: Boolean = false,
    ) {
        synchronized(zielLock) {
            _isRecording.value = true
            if (_startedAtMs.value != startedAtMs) _zielSnapshot.value = null
            _startedAtMs.value = startedAtMs
        }
        _isPaused.value = paused
        _isAutoPaused.value = paused && autoPaused
        _points.value = points
        _lastPoint.value = points.lastOrNull()
        _pointCount.value = points.size
        _gpsSilentMinutes.value = null
        _lastError.value = null
    }

    /**
     * Setzt den [zielSnapshot] — aber nur, wenn noch dieselbe Aufzeichnung
     * laeuft, fuer die er berechnet wurde ([fuerStartMs]): Er wird auf IO
     * geladen, und ein spaetes Ergebnis darf nicht in eine neue Tour rutschen.
     */
    internal fun publishZielSnapshot(fuerStartMs: Long, snapshot: ZielSnapshot?) {
        // Unter [zielLock]: Pruefen und Setzen laufen auf IO, Start und Stopp
        // auf dem Hauptthread. Ohne Sperre koennte ein Stopp genau zwischen
        // Pruefung und Setzen fallen, und der Snapshot bliebe nach der Tour
        // stehen.
        synchronized(zielLock) {
            if (_isRecording.value && _startedAtMs.value == fuerStartMs) _zielSnapshot.value = snapshot
        }
    }

    /**
     * Vergisst den letzten Uhr-Puls. Beim Start einer NEUEN Aufzeichnung
     * aufgerufen: Ein Wert aus einer frueheren Fahrt im selben Prozess darf
     * nicht als Rueckfall in die neue Fahrt rutschen — eine laufende Uhr
     * meldet sich ohnehin sekuendlich neu.
     */
    internal fun clearHeartRate() {
        _heartRateBpm.value = null
    }

    internal fun publishPaused(paused: Boolean, auto: Boolean = false) {
        _isPaused.value = paused
        _isAutoPaused.value = paused && auto
    }

    internal fun publishPoint(point: TrackPoint, distanceKm: Double, speedKmh: Double?) {
        _points.value = _points.value + point
        _lastPoint.value = point
        _pointCount.value = _points.value.size
        _distanceKm.value = distanceKm
        _speedKmh.value = speedKmh
        _gpsSilentMinutes.value = null
    }

    internal fun publishTick(elapsedMs: Long, speedKmh: Double?, gpsSilentMinutes: Int? = null) {
        _elapsedMs.value = elapsedMs
        _speedKmh.value = speedKmh
        _gpsSilentMinutes.value = gpsSilentMinutes
    }

    internal fun publishStopped(finishedRideId: String?) {
        synchronized(zielLock) {
            _isRecording.value = false
            _startedAtMs.value = null
            _zielSnapshot.value = null
        }
        _isPaused.value = false
        _isAutoPaused.value = false
        _elapsedMs.value = 0L
        _distanceKm.value = 0.0
        _points.value = emptyList()
        _lastPoint.value = null
        _pointCount.value = 0
        _speedKmh.value = null
        _gpsSilentMinutes.value = null
        if (finishedRideId != null) {
            _lastFinishedRideId.value = finishedRideId
            _finishedRides.tryEmit(finishedRideId)
        }
    }

    internal fun publishError(message: String) {
        _lastError.value = message
    }

    /**
     * Die zuletzt **aus dem Journal gerettete** Tour. Regulaer beendete Touren
     * laufen ueber [publishStopped]; nur die Rettung nach einem Absturz meldet
     * hier. Wer nur auf frisch beendete Fahrten reagieren will (der Abschluss
     * auf der Uhr), erkennt daran die Nachzuegler: Sonst landeten die Saetze
     * einer alten Tour auf der Uhr, sobald die naechste dort gestartet wird.
     */
    @Volatile
    var lastRecoveredRideId: String? = null
        private set

    internal fun publishFinishedRide(rideId: String) {
        lastRecoveredRideId = rideId
        _lastFinishedRideId.value = rideId
        _finishedRides.tryEmit(rideId)
    }

    /**
     * Registriert den Empfaenger fuer Uhr-Positionsproben fuer die Dauer einer
     * Aufzeichnung (siehe [watchSampleSink]). Aufgerufen vom [RecordingService]
     * bei `startRecording`/`continueFromJournal`.
     */
    internal fun attachWatchSampleSink(sink: (SensorSample) -> Unit) {
        watchSampleSink = sink
    }

    /** Loest die Registrierung von [attachWatchSampleSink] wieder — Ende der Aufzeichnung. */
    internal fun detachWatchSampleSink() {
        watchSampleSink = null
    }

    /** Setzt, ob gerade eine Uhr erreichbar ist (siehe [watchConnected]). */
    internal fun publishWatchConnected(connected: Boolean) {
        _watchConnected.value = connected
    }
}

package de.trailscape.wear.record

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationData
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import de.trailscape.core.Befehl
import de.trailscape.core.PFAD_BEFEHL_AN_TELEFON
import de.trailscape.core.SensorSample
import de.trailscape.core.TrackPoint
import de.trailscape.core.formatDuration
import de.trailscape.core.i18n.formatDistanceKm
import de.trailscape.core.kodiereBefehl
import de.trailscape.wear.MainActivity
import de.trailscape.wear.WearLocale
import de.trailscape.wear.R
import de.trailscape.wear.comm.PhoneLink
import de.trailscape.wear.comm.SensorSender
import de.trailscape.wear.comm.WearRideSync
import de.trailscape.wear.exercise.ExerciseRecorder
import de.trailscape.wear.exercise.ermittleFaehigkeiten
import de.trailscape.wear.localized
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Der Vordergrunddienst, der eine Ausfahrt aufzeichnet.
 *
 * Haelt den [androidx.health.services.client.ExerciseClient], puffert
 * Sensordaten fuer das Telefon ([SensorSender], siehe dortiger Klassen-KDoc),
 * sichert die eigenen Punkte fortlaufend ([FahrtJournal]) und schreibt ein
 * schlankes Ereignisprotokoll ([RecordingJournal]).
 *
 * Warum ueberhaupt ein Vordergrunddienst und KEIN WakeLock: Health Services
 * haelt die Uebung genau so lange am Leben, wie ein Dienst mit
 * `foregroundServiceType="health|location"` laeuft — mehr braucht es nicht.
 * Ein zusaetzlicher WakeLock wuerde die CPU wachhalten und unnoetig Akku
 * kosten, ohne dass Health Services das verlangt. Der Dienst darf und soll
 * schlafen; die Daten kommen trotzdem, notfalls gebatcht.
 *
 * Der Dienst ist bewusst NICHT `START_STICKY` und stellt sich nach einem
 * Prozesstod auch nicht wieder her: Ein automatischer Neustart der Uebung ohne
 * Nutzerinteraktion waere riskanter als gar keiner (doppelt gezaehlte Distanz,
 * verwaiste Health-Services-Session). Das bis dahin Gefahrene geht trotzdem
 * nicht verloren, auch ohne Telefon: Die Punkte stehen im [FahrtJournal], und
 * [FahrtRettung] macht daraus beim naechsten Start eine Tour.
 *
 * ## Wer meldet was ans Telefon
 * Dieser Dienst — und ausschliesslich er — meldet jeden TATSAECHLICH
 * vollzogenen Zustandswechsel (Start/Pause/Weiter/Ende) per [Befehl] an
 * [PFAD_BEFEHL_AN_TELEFON], unabhaengig davon, ob ein Tipp auf der Uhr oder
 * ein vom Telefon weitergereichter Fernbefehl (siehe
 * [de.trailscape.wear.comm.CommandListenerService]) ihn ausgeloest hat —
 * siehe [RecordingStatus]s Klassen-KDoc fuer die Begruendung dieser
 * Symmetrie.
 *
 * Einzige Ausnahme: Ein Ende, das vom Telefon kommt („Tour am Telefon
 * beendet", [ACTION_STOP_VOM_TELEFON]), wird nicht zurueckgemeldet — das
 * Telefon weiss es schon, und ein `stopp` von hier liefe dort ein zweites
 * Mal durch den Stopp-Pfad.
 */
class RecordingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateMutex = Mutex()

    private var journal: RecordingJournal? = null

    @Volatile
    private var fahrtJournal: FahrtJournal? = null
    private lateinit var recorder: ExerciseRecorder
    private lateinit var sensorSender: SensorSender

    /**
     * Wall-Clock-Zeitpunkt des letzten Bootvorgangs.
     *
     * Health Services stempelt jeden Datenpunkt mit `timeDurationFromBoot` —
     * einem Offset seit dem Systemstart, NICHT mit einer Uhrzeit. Erst dieser
     * Bezugspunkt macht daraus einen Zeitstempel, den das Telefon mit seiner
     * eigenen Zeitachse abgleichen kann (siehe `LocationFusion` in `:core`,
     * die genau solche, leicht unsortiert eintreffenden Zeitstempel erwartet).
     */
    private var bootZeitpunkt: Instant? = null

    private var startMs = 0L
    private var startElapsedMs = 0L
    /** Alle Zeiten [SystemClock.elapsedRealtime]. Unveraenderlich, darum ohne Sperre lesbar. */
    @Volatile
    private var pausen = Pausen()

    @Volatile
    private var laeuft = false
    private var distanzM = 0.0
    private var letztesTempoMps: Double? = null
    private var benachrichtigungsZaehler = 0

    @Volatile
    private var letzteHf: Int? = null

    private val punkteLock = Any()
    private val aufgezeichnetePunkte = ArrayList<TrackPoint>()
    private var hfSumme = 0L
    private var hfAnzahl = 0
    private var hfMax: Int? = null
    private var letzteHoeheM: Double? = null
    private var hoehenmeterM = 0.0
    private val hfProben = HfProben()

    /**
     * Die Uebung laeuft und das Telefon hat von DIESER Aufzeichnung ein
     * [Befehl.START] bekommen. Vorher darf weder ein Fehlschlag noch der
     * Stopp-Knopf ein `stopp` senden: Es beendete eine Fahrt, die auf dem
     * Telefon unabhaengig laeuft. Wegen dieser Uhr kann dort vorher keine
     * laufen — nur [Befehl.START] startet sie, Sensordaten nie.
     */
    @Volatile
    private var startGemeldet = false

    /** Erfuellt, sobald Health Services das Ende der Uebung gemeldet hat — danach kommen keine Daten mehr. */
    @Volatile
    private var uebungsEnde = CompletableDeferred<Unit>()

    private var beginneJob: Job? = null
    private var ereignisJob: Job? = null
    private var chronometerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        legeBenachrichtigungskanalAn()
        recorder = ExerciseRecorder(HealthServices.getClient(this).exerciseClient)
        sensorSender = SensorSender(applicationContext, scope)
        FahrtRettung.starte(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!gehInDenVordergrund()) {
                    RecordingStatus.setzeFehler(localized().getString(R.string.wear_error_foreground_service))
                    RecordingStatus.setzePhase(RecordingStatus.Phase.FEHLER)
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Der Guard muss SYNCHRON gesetzt werden, bevor die Coroutine
                // loslaeuft: Zwei schnelle START-Aufrufe (z. B. ein Tipp
                // gefolgt von einem gerade eintreffenden Fernbefehl) kamen
                // sonst beide durch `!laeuft` (der Dispatch auf den IO-Thread
                // dauert spuerbar laenger) und bereiteten die Uebung doppelt
                // vor. Schlaegt die Vorbereitung fehl, setzt `scheitere()` den
                // Guard zurueck — ein spaeterer START kann es erneut versuchen.
                if (!laeuft) {
                    laeuft = true
                    beginneJob = scope.launch { beginneVersuch() }
                }
            }

            ACTION_PAUSE -> {
                if (!laeuft) {
                    stopSelf()
                } else {
                    scope.launch { pausiere() }
                }
            }

            ACTION_RESUME -> {
                if (!laeuft) {
                    stopSelf()
                } else {
                    scope.launch { setzeFort() }
                }
            }

            ACTION_STOP -> {
                if (!laeuft) {
                    stopSelf()
                } else {
                    scope.launch { beendeVersuch("benutzer") }
                }
            }

            ACTION_STOP_VOM_TELEFON -> {
                if (!laeuft) {
                    stopSelf()
                } else {
                    scope.launch { beendeVersuch("telefon", telefonMelden = false) }
                }
            }

            else -> stopSelf()
        }
        // Kein START_STICKY: siehe Klassendoc.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val warAktiv = laeuft
        laeuft = false
        beginneJob?.cancel()
        ereignisJob?.cancel()
        chronometerJob?.cancel()
        sensorSender.stoppe()
        runCatching { journal?.ende(System.currentTimeMillis(), "destroy") }
        journal = null
        // Mitten in der Fahrt beendet: Das Speichern uebernimmt die Rettung,
        // abseits des Hauptthreads. War die Fahrt nicht mehr aktiv, gehoert
        // das Journal schon beendeVersuch/scheitere.
        if (warAktiv) {
            fahrtJournal?.let { FahrtRettung.uebernimm(this, it, aktuellerStand()) }
            fahrtJournal = null
        }
        if (warAktiv && (RecordingStatus.phase.value == RecordingStatus.Phase.LAEUFT ||
                RecordingStatus.phase.value == RecordingStatus.Phase.PAUSIERT ||
                RecordingStatus.phase.value == RecordingStatus.Phase.VORBEREITEN)
        ) {
            RecordingStatus.setzePhase(RecordingStatus.Phase.BEREIT)
        }
        scope.cancel()
        super.onDestroy()
    }

    // --- Ablauf --------------------------------------------------------------

    private suspend fun beginneVersuch() {
        // `laeuft` steht bereits: onStartCommand setzt den Guard synchron
        // vor dem Start dieser Coroutine (Doppel-START-Schutz).
        stateMutex.withLock {
            if (!laeuft) return
            RecordingStatus.zuruecksetzen()
            distanzM = 0.0
            pausen = Pausen()
            letztesTempoMps = null
            letzteHf = null
            synchronized(punkteLock) {
                aufgezeichnetePunkte.clear()
                hfSumme = 0L
                hfAnzahl = 0
                hfMax = null
                letzteHoeheM = null
                hoehenmeterM = 0.0
                hfProben.leere()
            }
            startGemeldet = false
            uebungsEnde = CompletableDeferred()

            startMs = System.currentTimeMillis()
            RecordingStatus.setzeStart(startMs)
            startElapsedMs = SystemClock.elapsedRealtime()
            bootZeitpunkt = Instant.ofEpochMilli(startMs - startElapsedMs)

            val verzeichnis = getExternalFilesDir(null) ?: filesDir
            journal = RecordingJournal(RecordingJournal.datei(verzeichnis, startMs))
            // Ein voller Speicher darf die Fahrt nicht verhindern: Regulaer
            // gespeichert wird aus dem RAM, es fehlt dann nur die Absicherung.
            fahrtJournal = FahrtJournal(FahrtJournal.verzeichnis(filesDir), startMs)
                .also { neu -> runCatching { neu.oeffne() } }
        }

        try {
            val client = HealthServices.getClient(this).exerciseClient
            val bericht = ermittleFaehigkeiten(client)
            if (!laeuft) return
            RecordingStatus.setzeBericht(bericht)

            journal?.beginn(
                startMs = startMs,
                hinweis = "${bericht.unterstuetzteNamen.size} Datentypen, absolute Hoehe: " +
                    if (bericht.hatAbsoluteHoehe) "ja" else "nein",
            )

            if (!bericht.radfahrenUnterstuetzt || bericht.angeforderte.isEmpty()) {
                scheitere(localized().getString(R.string.wear_error_no_cycling))
                return
            }

            sensorSender.starte()

            // Erst zuhoeren, dann vorwaermen, dann starten. Andersherum gingen
            // Callback-Ereignisse der Aufwaermphase verloren.
            ereignisJob?.cancel()
            ereignisJob = scope.launch { sammleEreignisse() }

            RecordingStatus.setzePhase(RecordingStatus.Phase.VORBEREITEN)
            recorder.vorbereiten(bericht.angeforderte)
            if (!laeuft) return
            journal?.notiz(System.currentTimeMillis(), "prepareExercise abgeschlossen")

            recorder.starten(bericht.angeforderte)
            if (!laeuft) return
            journal?.notiz(System.currentTimeMillis(), "startExercise abgeschlossen")

            stateMutex.withLock {
                if (!laeuft) return
                // Der Chronometer laeuft ab dem tatsaechlichen Start der Uebung,
                // nicht ab dem Vorwaermen.
                startElapsedMs = SystemClock.elapsedRealtime()
                RecordingStatus.beginnePraesenz()
                RecordingStatus.setzePhase(RecordingStatus.Phase.LAEUFT)
                startGemeldet = true
                benachrichtigeTelefon(Befehl.START)
                starteChronometer()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            scheitere(e.message ?: e::class.java.simpleName)
        }
    }

    private suspend fun sammleEreignisse() {
        recorder.ereignisse().collect { ereignis ->
            when (ereignis) {
                is ExerciseRecorder.Ereignis.Registriert ->
                    journal?.notiz(System.currentTimeMillis(), "Callback registriert")

                is ExerciseRecorder.Ereignis.RegistrierungFehlgeschlagen -> {
                    journal?.notiz(
                        System.currentTimeMillis(),
                        "Callback-Registrierung fehlgeschlagen: ${ereignis.ursache}",
                    )
                    scheitere(
                        localized().getString(
                            R.string.wear_error_callback,
                            ereignis.ursache.message ?: ereignis.ursache::class.java.simpleName,
                        ),
                    )
                }

                // Sensorverfuegbarkeit und Rundenzusammenfassungen waren fuer
                // die Geraeteanalyse des Spikes interessant (siehe
                // RecordingJournal-KDoc), nicht fuer den Betrieb dieser App —
                // bewusst nicht mehr protokolliert.
                is ExerciseRecorder.Ereignis.Verfuegbarkeit,
                is ExerciseRecorder.Ereignis.Runde,
                -> Unit

                is ExerciseRecorder.Ereignis.Aktualisierung -> verarbeite(ereignis.update)
            }
        }
    }

    private suspend fun verarbeite(update: ExerciseUpdate) {
        // Auch die Meldung des Endes kann noch Messwerte tragen.
        verarbeiteMesswerte(update)
        verarbeitePositionen(update)
        fahrtJournal?.schreibeWennFaellig(SystemClock.elapsedRealtime(), ::aktuellerStand)

        if (update.exerciseStateInfo.state.isEnded) {
            uebungsEnde.complete(Unit)
            // Antwort auf das eigene Beenden: beendeVersuch wartet nur darauf.
            if (!laeuft) return
            // Health Services kann eine Uebung auch von sich aus beenden
            // (System-Eingriff, ein anderer Trainingsdienst uebernimmt). Ohne
            // diesen Zweig liefe der Vordergrunddienst weiter, obwohl die
            // Uebung, auf die er sich stuetzt, gar nicht mehr existiert.
            beendeVersuch("health_services")
        }
    }

    /** Pausenfreie Zeit seit dem Start der Uebung (0 waehrend des Vorwaermens). */
    private fun laufzeitBis(jetztElapsedMs: Long): Long {
        if (!startGemeldet) return 0L
        return (jetztElapsedMs - startElapsedMs - pausen.dauerBis(jetztElapsedMs)).coerceAtLeast(0L)
    }

    private fun aktuellerStand(): FahrtJournal.Stand = synchronized(punkteLock) {
        FahrtJournal.Stand(
            laufzeitMs = laufzeitBis(SystemClock.elapsedRealtime()),
            distanzM = distanzM,
            hfSumme = hfSumme,
            hfAnzahl = hfAnzahl,
            hfMax = hfMax,
            telefonDurchgehend = RecordingStatus.telefonDurchgehendDabei(),
        )
    }

    private fun verarbeiteMesswerte(update: ExerciseUpdate) {
        val boot = bootZeitpunkt ?: return
        for (punkt in update.latestMetrics.sampleDataPoints) {
            if (punkt.dataType == DataType.LOCATION) continue
            val wert = (punkt.value as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: continue
            val zeitMs = boot.toEpochMilli() + punkt.timeDurationFromBoot.toMillis()

            when (punkt.dataType) {
                DataType.HEART_RATE_BPM -> {
                    val bpm = wert.toInt()
                    val gueltig = bpm.takeIf { it in 25..250 }
                    letzteHf = gueltig
                    if (gueltig != null) {
                        synchronized(punkteLock) {
                            hfProben.merke(zeitMs, gueltig)
                            hfSumme += gueltig
                            hfAnzahl++
                            hfMax = maxOf(hfMax ?: gueltig, gueltig)
                        }
                    }
                    RecordingStatus.setzeHf(gueltig)
                    sensorSender.probe(SensorSample(zeitMs = zeitMs, hf = gueltig))
                }

                // Health Services liefert m/s; SensorSample.tempoMps auch,
                // die Uhr-Anzeige will km/h.
                DataType.SPEED -> {
                    if (wert >= 0.0) {
                        letztesTempoMps = wert
                        RecordingStatus.setzeTempo(wert * 3.6)
                    }
                }
            }
        }

        for (punkt in update.latestMetrics.intervalDataPoints) {
            if (punkt.dataType != DataType.DISTANCE) continue
            // DISTANCE ist ein Zuwachs pro Intervall, kein Gesamtwert.
            val zuwachs = (punkt.value as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0.0 } ?: continue
            distanzM += zuwachs
            RecordingStatus.setzeDistanz(distanzM / 1000.0)
        }

        for (punkt in update.latestMetrics.cumulativeDataPoints) {
            if (punkt.dataType != DataType.DISTANCE_TOTAL) continue
            // Der Gesamtwert der Uhr sticht die selbst summierten Zuwaechse
            // oben — er ueberlebt auch eine verpasste Zustellung.
            val total = punkt.total.toDouble().takeIf { it.isFinite() && it >= 0.0 } ?: continue
            distanzM = total
            RecordingStatus.setzeDistanz(distanzM / 1000.0)
        }
    }

    private fun verarbeitePositionen(update: ExerciseUpdate) {
        val boot = bootZeitpunkt ?: return
        val gemeldete = update.latestMetrics.getData(DataType.LOCATION)
        if (gemeldete.isEmpty()) return

        for (punkt in gemeldete) {
            val ort: LocationData = punkt.value
            if (!ort.latitude.isFinite() || !ort.longitude.isFinite()) continue
            // altitude ist Double.NaN/Infinite, wenn die Uhr keine gueltige Hoehe
            // liefert — ungeprueft weitergereicht wuerde daraus im Wire-Format
            // ein "NaN", das kein JSON-Parser annimmt.
            val hoehe = ort.altitude.takeIf { it.isFinite() }
            val genauigkeit = (punkt.accuracy as? LocationAccuracy)
                ?.horizontalPositionErrorMeters
                ?.takeIf { it.isFinite() && it >= 0.0 }
            val gemessenMs = punkt.timeDurationFromBoot.toMillis()
            val zeitMs = boot.toEpochMilli() + gemessenMs

            // Nach der Messzeit, nicht nach der Ankunft: Beim Pausieren leert
            // Health Services seinen Puffer, die letzten gefahrenen Meter
            // kommen also erst danach an.
            val istPausiert = pausen.enthaelt(gemessenMs)
            val genauigkeitOk = genauigkeit == null || genauigkeit <= 50.0
            if (!istPausiert && genauigkeitOk) {
                val trackPunkt = synchronized(punkteLock) {
                    val neu = TrackPoint(
                        lat = ort.latitude,
                        lon = ort.longitude,
                        ele = hoehe,
                        time = zeitMs,
                        hr = hfProben.naechste(zeitMs),
                    )
                    aufgezeichnetePunkte += neu
                    if (hoehe != null) {
                        val vorher = letzteHoeheM
                        if (vorher != null) {
                            val delta = hoehe - vorher
                            if (delta >= 2.0 && delta < 50.0) {
                                hoehenmeterM += delta
                                letzteHoeheM = hoehe
                                RecordingStatus.setzeHoehenmeter(hoehenmeterM.toInt())
                            } else if (delta <= -2.0) {
                                letzteHoeheM = hoehe
                            }
                        } else {
                            letzteHoeheM = hoehe
                        }
                    }
                    neu
                }
                // Ausserhalb von punkteLock: Das Journal holt sich beim Schreiben
                // unter seiner eigenen Sperre den Stand, der punkteLock braucht.
                fahrtJournal?.punkt(trackPunkt)
            }

            sensorSender.probe(
                SensorSample(
                    zeitMs = zeitMs,
                    lat = ort.latitude,
                    lon = ort.longitude,
                    hoeheM = hoehe,
                    genauigkeitM = genauigkeit,
                    tempoMps = letztesTempoMps,
                    hf = letzteHf,
                ),
            )
        }
    }

    private suspend fun pausiere() {
        stateMutex.withLock {
            if (!laeuft || pausen.laeuft || RecordingStatus.phase.value != RecordingStatus.Phase.LAEUFT) return
            // Vor dem Aufruf: Schon waehrend er laeuft, kommen gepufferte Punkte an.
            pausen = pausen.beginne(SystemClock.elapsedRealtime())
            runCatching { recorder.pausieren() }
                .onFailure { journal?.notiz(System.currentTimeMillis(), "pauseExercise fehlgeschlagen: $it") }
            journal?.notiz(System.currentTimeMillis(), "pausiert")
            RecordingStatus.pausierePraesenz()
            fahrtJournal?.schreibe(SystemClock.elapsedRealtime(), aktuellerStand())
            RecordingStatus.setzePhase(RecordingStatus.Phase.PAUSIERT)
            benachrichtigeTelefon(Befehl.PAUSE)
        }
    }

    private suspend fun setzeFort() {
        stateMutex.withLock {
            if (!laeuft || !pausen.laeuft) return
            pausen = pausen.beende(SystemClock.elapsedRealtime())
            runCatching { recorder.fortsetzen() }
                .onFailure { journal?.notiz(System.currentTimeMillis(), "resumeExercise fehlgeschlagen: $it") }
            journal?.notiz(System.currentTimeMillis(), "fortgesetzt")
            RecordingStatus.setzePraesenzFort()
            fahrtJournal?.schreibe(SystemClock.elapsedRealtime(), aktuellerStand())
            RecordingStatus.setzePhase(RecordingStatus.Phase.LAEUFT)
            benachrichtigeTelefon(Befehl.WEITER)
        }
    }

    /**
     * Der eine Weg zum Ende: Sensoren aus, Uebung beenden, Journal schliessen,
     * [RecordingStatus.Phase.BEENDET] (Abschlussbild), Dienst beenden.
     *
     * @param telefonMelden `false` nur, wenn das Ende vom Telefon kommt
     *   ([ACTION_STOP_VOM_TELEFON]): Das Telefon hat dann schon beendet und
     *   gespeichert, ein `stopp` zurueck wuerde dort nur einen zweiten
     *   Stopp-Durchlauf anstossen. Vor [startGemeldet] wird nie gemeldet.
     */
    private suspend fun beendeVersuch(grund: String, telefonMelden: Boolean = true) {
        withContext(NonCancellable) {
            stateMutex.withLock {
                if (!laeuft) {
                    stopSelf()
                    return@withLock
                }
                laeuft = false
                // Laufzeit und Telefon-Praesenz zum Zeitpunkt des Stopps, nicht
                // nach dem Warten auf die letzten Daten.
                val lokaleLaufzeitMs = laufzeitBis(SystemClock.elapsedRealtime())
                val telefonHatAlles = RecordingStatus.telefonDurchgehendDabei()
                beginneJob?.cancel()
                chronometerJob?.cancel()
                sensorSender.stoppe()

                // Health Services leert beim Beenden die Sensorpuffer und
                // meldet danach das Ende (ExerciseClient.endExerciseAsync). Erst
                // dann darf der Callback weg — sonst fehlt das letzte Buendel,
                // bei dunklem Display bis zu Minuten der Fahrt.
                runCatching { recorder.beenden() }
                    .onSuccess {
                        if (startGemeldet) withTimeoutOrNull(LETZTE_DATEN_WARTEN_MS) { uebungsEnde.await() }
                    }
                    .onFailure { journal?.notiz(System.currentTimeMillis(), "endExercise fehlgeschlagen: $it") }
                ereignisJob?.cancel()

                journal?.ende(System.currentTimeMillis(), grund)
                journal = null

                // Standalone-Speicherung auf der Uhr: immer dann, wenn das Telefon
                // nicht die GANZE Fahrt mitaufgezeichnet hat (z. B. Ausfahrt ohne
                // Handy) — auch wenn es das Ende ausgeloest hat, denn es kann
                // erst unterwegs dazugekommen sein.
                val punkteJournal = fahrtJournal
                fahrtJournal = null
                var sollSyncStarten = false
                if (telefonHatAlles) {
                    punkteJournal?.loesche()
                } else {
                    // Zuerst ins Journal: Stirbt der Prozess beim Speichern oder
                    // schlaegt es fehl, holt die Rettung die Fahrt nach.
                    punkteJournal?.schreibe(
                        SystemClock.elapsedRealtime(),
                        aktuellerStand().copy(laufzeitMs = lokaleLaufzeitMs, telefonDurchgehend = false),
                    )
                    val (punkteKopie, avgHr, maxHr) = synchronized(punkteLock) {
                        val avg = if (hfAnzahl > 0) (hfSumme / hfAnzahl).toInt() else null
                        Triple(aufgezeichnetePunkte.toList(), avg, hfMax)
                    }
                    val ride = WearRideStore.baueStandaloneRide(
                        startMs = startMs,
                        laufzeitMs = lokaleLaufzeitMs,
                        healthDistanzKm = distanzM / 1000.0,
                        points = punkteKopie,
                        avgHrFallback = avgHr,
                        maxHrFallback = maxHr,
                        namePrefix = localized().getString(R.string.wear_standalone_ride_prefix),
                    )
                    if (ride != null) {
                        val summary = runCatching {
                            WearRideStore.instance(applicationContext).saveRide(ride, synced = false)
                        }.getOrNull()
                        RecordingStatus.setzeLokaleZusammenfassung(summary)
                        sollSyncStarten = summary != null
                        if (summary != null) punkteJournal?.loesche() else punkteJournal?.gibFrei()
                    } else {
                        punkteJournal?.loesche()
                    }
                }

                // Transition UI immediately so Stop never blocks waiting on the network.
                RecordingStatus.setzePhase(RecordingStatus.Phase.BEENDET)
                if (telefonMelden && startGemeldet) benachrichtigeTelefonSuspend(Befehl.STOPP)
                if (sollSyncStarten) {
                    kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                        WearRideSync.synchronisiereAlle(applicationContext)
                    }
                }

                ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun scheitere(text: String) {
        withContext(NonCancellable) {
            stateMutex.withLock {
                if (!laeuft) return@withLock
                laeuft = false
                beginneJob?.cancel()
                ereignisJob?.cancel()
                chronometerJob?.cancel()
                RecordingStatus.setzeFehler(text)
                RecordingStatus.setzePhase(RecordingStatus.Phase.FEHLER)
                journal?.notiz(System.currentTimeMillis(), "Abbruch: $text")
                journal?.ende(System.currentTimeMillis(), "fehler")
                journal = null
                sensorSender.stoppe()
                runCatching { recorder.beenden() }
                // Scheitert es mitten in der Fahrt, bleibt das bis dahin Gefahrene erhalten.
                fahrtJournal?.let { FahrtRettung.uebernimm(this@RecordingService, it, aktuellerStand()) }
                fahrtJournal = null
                if (startGemeldet) benachrichtigeTelefonSuspend(Befehl.STOPP)
                ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    /** Meldet einen tatsaechlich vollzogenen Zustandswechsel ans Telefon — siehe Klassen-KDoc. */
    private fun benachrichtigeTelefon(cmd: String) {
        PhoneLink.sendeBestEffort(scope, applicationContext, PFAD_BEFEHL_AN_TELEFON, kodiereBefehl(Befehl(cmd)))
    }

    /** Wartet beim Dienstende kurz auf die Zustellung, bevor `stopSelf()` den Scope abbricht. */
    private suspend fun benachrichtigeTelefonSuspend(cmd: String) {
        kotlinx.coroutines.withTimeoutOrNull(2_000L) {
            PhoneLink.sende(applicationContext, PFAD_BEFEHL_AN_TELEFON, kodiereBefehl(Befehl(cmd)))
        }
    }

    // --- Chronometer -----------------------------------------------------------

    /**
     * Eigener Chronometer, sekuendlich. Siehe [RecordingStatus.laufzeitMs] fuer
     * die Begruendung, warum die Dauer nicht aus dem `ExerciseUpdate` kommt.
     *
     * Treibt nebenbei die Benachrichtigung: eigener Takt statt an GPS-Fixe
     * gekoppelt, sonst bliebe der Text bei schwachem GPS oder waehrend einer
     * Pause stehen, obwohl die Ausfahrt weiterlaeuft.
     */
    private fun starteChronometer() {
        chronometerJob?.cancel()
        benachrichtigungsZaehler = 0
        chronometerJob = scope.launch {
            while (isActive) {
                val jetztElapsed = SystemClock.elapsedRealtime()
                RecordingStatus.setzeLaufzeit(laufzeitBis(jetztElapsed))
                fahrtJournal?.schreibeWennFaellig(jetztElapsed, ::aktuellerStand)

                benachrichtigungsZaehler++
                if (benachrichtigungsZaehler % BENACHRICHTIGUNG_ALLE_S == 0) {
                    aktualisiereBenachrichtigung()
                }
                delay(1_000)
            }
        }
    }

    // --- Vordergrund + Ongoing Activity --------------------------------------

    private fun gehInDenVordergrund(): Boolean = try {
        val typ = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, baueBenachrichtigung(), typ)
        true
    } catch (_: Exception) {
        false
    }

    private fun aktualisiereBenachrichtigung() {
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, baueBenachrichtigung())
    }

    /**
     * Vordergrund-Benachrichtigung mit aufgesetzter Ongoing Activity.
     *
     * Die Ongoing Activity ist reine Jetpack-Verzierung der Notification —
     * es gibt keine eigene Berechtigung dafuer. Was sie braucht, ist
     * POST_NOTIFICATIONS, und zwar fuer die Notification selbst.
     */
    private fun baueBenachrichtigung(): android.app.Notification {
        val tippIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val laufzeitS = (RecordingStatus.laufzeitMs.value / 1000).toInt()
        val texte = localized()
        val text = texte.getString(
            R.string.wear_notification_progress,
            formatDuration(laufzeitS),
            formatDistanceKm(RecordingStatus.distanzKm.value, WearLocale.current(this)),
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(texte.getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(tippIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)

        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_launcher)
            .setTouchIntent(tippIntent)
            .setStatus(Status.Builder().addTemplate(text).build())
            .build()
            .apply(applicationContext)

        return builder.build()
    }

    private fun legeBenachrichtigungskanalAn() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        // Bei jedem Dienststart neu anlegen, auch wenn es den Kanal schon
        // gibt: Das aendert nur Name und Beschreibung — so folgen sie einer
        // inzwischen umgestellten Systemsprache der Uhr (docs/i18n.md, D).
        val texte = localized()
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                texte.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = texte.getString(R.string.notification_channel_description)
            },
        )
    }

    companion object {
        const val ACTION_START = "de.trailscape.wear.START"
        const val ACTION_PAUSE = "de.trailscape.wear.PAUSE"
        const val ACTION_RESUME = "de.trailscape.wear.RESUME"
        const val ACTION_STOP = "de.trailscape.wear.STOP"

        /** Wie [ACTION_STOP], aber vom Telefon ausgeloest — ohne Rueckmeldung (siehe [beendeVersuch]). */
        const val ACTION_STOP_VOM_TELEFON = "de.trailscape.wear.STOP_VOM_TELEFON"

        private const val CHANNEL_ID = "aufzeichnung"
        private const val NOTIFICATION_ID = 1

        /** Alle wie vielen Sekunden-Ticks des Chronometers die Benachrichtigung neu gebaut wird. */
        private const val BENACHRICHTIGUNG_ALLE_S = 15

        /** So lange wartet das Beenden hoechstens auf die letzten Daten von Health Services. */
        private const val LETZTE_DATEN_WARTEN_MS = 3_000L
    }
}

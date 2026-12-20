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

/**
 * Der Vordergrunddienst, der eine Ausfahrt aufzeichnet.
 *
 * Haelt den [androidx.health.services.client.ExerciseClient], puffert
 * Sensordaten fuer das Telefon ([SensorSender], siehe dortiger Klassen-KDoc)
 * und schreibt ein schlankes Ereignisprotokoll ([RecordingJournal]).
 *
 * Warum ueberhaupt ein Vordergrunddienst und KEIN WakeLock: Health Services
 * haelt die Uebung genau so lange am Leben, wie ein Dienst mit
 * `foregroundServiceType="health|location"` laeuft — mehr braucht es nicht.
 * Ein zusaetzlicher WakeLock wuerde die CPU wachhalten und unnoetig Akku
 * kosten, ohne dass Health Services das verlangt. Der Dienst darf und soll
 * schlafen; die Daten kommen trotzdem, notfalls gebatcht.
 *
 * Der Dienst ist bewusst NICHT `START_STICKY` und stellt sich nach einem
 * Prozesstod auch nicht wieder her — die laufende Ausfahrt bleibt dann auf
 * dem Telefon (dessen eigene Aufzeichnung unabhaengig weiterlaeuft) und im
 * schlanken [RecordingJournal] auf der Uhr nachvollziehbar; ein automatischer
 * Neustart der Uebung ohne Nutzerinteraktion waere riskanter als gar keiner
 * (doppelt gezaehlte Distanz, verwaiste Health-Services-Session).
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
    private var pausiertSeitMs: Long? = null
    private var pausierteMs = 0L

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

    private var beginneJob: Job? = null
    private var ereignisJob: Job? = null
    private var chronometerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        legeBenachrichtigungskanalAn()
        recorder = ExerciseRecorder(HealthServices.getClient(this).exerciseClient)
        sensorSender = SensorSender(applicationContext, scope)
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
            pausierteMs = 0L
            pausiertSeitMs = null
            letztesTempoMps = null
            letzteHf = null
            synchronized(punkteLock) {
                aufgezeichnetePunkte.clear()
                hfSumme = 0L
                hfAnzahl = 0
                hfMax = null
                letzteHoeheM = null
                hoehenmeterM = 0.0
            }

            startMs = System.currentTimeMillis()
            RecordingStatus.setzeStart(startMs)
            startElapsedMs = SystemClock.elapsedRealtime()
            bootZeitpunkt = Instant.ofEpochMilli(startMs - startElapsedMs)

            val verzeichnis = getExternalFilesDir(null) ?: filesDir
            journal = RecordingJournal(RecordingJournal.datei(verzeichnis, startMs))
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
                RecordingStatus.setzePhase(RecordingStatus.Phase.LAEUFT)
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
        if (update.exerciseStateInfo.state.isEnded) {
            // Health Services kann eine Uebung auch von sich aus beenden
            // (System-Eingriff, ein anderer Trainingsdienst uebernimmt). Ohne
            // diesen Zweig liefe der Vordergrunddienst weiter, obwohl die
            // Uebung, auf die er sich stuetzt, gar nicht mehr existiert.
            beendeVersuch("health_services")
            return
        }
        verarbeiteMesswerte(update)
        verarbeitePositionen(update)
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
            val zeitMs = boot.toEpochMilli() + punkt.timeDurationFromBoot.toMillis()

            val istPausiert = pausiertSeitMs != null || RecordingStatus.phase.value == RecordingStatus.Phase.PAUSIERT
            val genauigkeitOk = genauigkeit == null || genauigkeit <= 50.0
            if (!istPausiert && genauigkeitOk) {
                synchronized(punkteLock) {
                    aufgezeichnetePunkte += TrackPoint(
                        lat = ort.latitude,
                        lon = ort.longitude,
                        ele = hoehe,
                        time = zeitMs,
                        hr = letzteHf?.takeIf { it in 25..250 },
                    )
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
                }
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
            if (!laeuft || pausiertSeitMs != null || RecordingStatus.phase.value != RecordingStatus.Phase.LAEUFT) return
            runCatching { recorder.pausieren() }
                .onFailure { journal?.notiz(System.currentTimeMillis(), "pauseExercise fehlgeschlagen: $it") }
            pausiertSeitMs = SystemClock.elapsedRealtime()
            journal?.notiz(System.currentTimeMillis(), "pausiert")
            RecordingStatus.setzePhase(RecordingStatus.Phase.PAUSIERT)
            benachrichtigeTelefon(Befehl.PAUSE)
        }
    }

    private suspend fun setzeFort() {
        stateMutex.withLock {
            if (!laeuft) return
            val seit = pausiertSeitMs ?: return
            runCatching { recorder.fortsetzen() }
                .onFailure { journal?.notiz(System.currentTimeMillis(), "resumeExercise fehlgeschlagen: $it") }
            pausierteMs += SystemClock.elapsedRealtime() - seit
            pausiertSeitMs = null
            journal?.notiz(System.currentTimeMillis(), "fortgesetzt")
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
     *   Stopp-Durchlauf anstossen.
     */
    private suspend fun beendeVersuch(grund: String, telefonMelden: Boolean = true) {
        withContext(NonCancellable) {
            stateMutex.withLock {
                if (!laeuft) {
                    stopSelf()
                    return@withLock
                }
                laeuft = false
                beginneJob?.cancel()
                ereignisJob?.cancel()
                chronometerJob?.cancel()
                sensorSender.stoppe()

                runCatching { recorder.beenden() }
                    .onFailure { journal?.notiz(System.currentTimeMillis(), "endExercise fehlgeschlagen: $it") }

                journal?.ende(System.currentTimeMillis(), grund)
                journal = null

                // Standalone-Speicherung auf der Uhr: immer dann, wenn das Telefon
                // nicht selbst mitaufgezeichnet hat (z. B. Ausfahrt ohne Handy).
                var sollSyncStarten = false
                if (telefonMelden && !RecordingStatus.hatTelefonMitaufgezeichnet) {
                    val (punkteKopie, avgHr, maxHr) = synchronized(punkteLock) {
                        val avg = if (hfAnzahl > 0) (hfSumme / hfAnzahl).toInt() else null
                        Triple(aufgezeichnetePunkte.toList(), avg, hfMax)
                    }
                    val jetztElapsed = SystemClock.elapsedRealtime()
                    val laufendPausiert = pausiertSeitMs?.let { (jetztElapsed - it).coerceAtLeast(0L) } ?: 0L
                    val lokaleLaufzeitMs = (jetztElapsed - startElapsedMs - pausierteMs - laufendPausiert).coerceAtLeast(0L)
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
                    }
                }

                // Transition UI immediately so Stop never blocks waiting on the network.
                RecordingStatus.setzePhase(RecordingStatus.Phase.BEENDET)
                if (telefonMelden) benachrichtigeTelefonSuspend(Befehl.STOPP)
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
                benachrichtigeTelefonSuspend(Befehl.STOPP)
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
                val offen = pausiertSeitMs?.let { SystemClock.elapsedRealtime() - it } ?: 0L
                RecordingStatus.setzeLaufzeit(
                    SystemClock.elapsedRealtime() - startElapsedMs - pausierteMs - offen,
                )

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
    }
}

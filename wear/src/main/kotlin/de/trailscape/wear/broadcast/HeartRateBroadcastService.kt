package de.trailscape.wear.broadcast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import de.trailscape.wear.MainActivity
import de.trailscape.wear.R
import de.trailscape.wear.localized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Eigenstaendiger Vordergrunddienst fuer das Senden der Herzfrequenz ueber
 * Standard-Bluetooth-LE (`0x180D` / `0x2A37`), z. B. direkt an Zwift auf dem
 * Tablet.
 *
 * Haelt neben dem BLE-GATT-Server eine schlanke `OngoingActivity` und einen
 * zeitlich begrenzten `PARTIAL_WAKE_LOCK`, damit die Uhr beim Absenken des
 * Handgelenks im 1-Sekunden-Takt weiter sendet.
 */
class HeartRateBroadcastService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var sensorSource: HeartRateSensorSource
    private lateinit var bleServer: BleHeartRateServer

    private var wakeLock: PowerManager.WakeLock? = null
    private var btReceiverRegistriert = false
    private var startJob: Job? = null
    private var tickerJob: Job? = null

    @Volatile
    private var aktiv = false

    @Volatile
    private var letzteHfBpm: Int? = null

    @Volatile
    private var sensorKontakt: Boolean? = null

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                scheitere(localized().getString(R.string.wear_hr_error_bt_off))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        legeBenachrichtigungskanalAn()
        sensorSource = HeartRateSensorSource(applicationContext)
        bleServer = BleHeartRateServer(
            context = applicationContext,
            listener = object : BleHeartRateServer.Listener {
                override fun onAdvertisingAktiv() {
                    if (!aktiv) return
                    val anzahl = HeartRateBroadcastStatus.verbundeneGeraeteAnzahl.value
                    val name = HeartRateBroadcastStatus.verbundenesGeraetName.value
                    HeartRateBroadcastStatus.setzeVerbindung(anzahl, name)
                    aktualisiereBenachrichtigung()
                }

                override fun onVerbindungGeaendert(anzahl: Int, ersterGeraeteName: String?) {
                    if (!aktiv) return
                    HeartRateBroadcastStatus.setzeVerbindung(anzahl, ersterGeraeteName)
                    aktualisiereBenachrichtigung()
                }

                override fun onAbonnentHinzugefuegt() {
                    if (!aktiv) return
                    sendeAktuellenPuls()
                }

                override fun onFehler(fehlerTyp: BleHeartRateServer.FehlerTyp) {
                    val stringId = when (fehlerTyp) {
                        BleHeartRateServer.FehlerTyp.BLUETOOTH_AUS -> R.string.wear_hr_error_bt_off
                        BleHeartRateServer.FehlerTyp.NICHT_UNTERSTUETZT -> R.string.wear_hr_error_unsupported
                        BleHeartRateServer.FehlerTyp.KEINE_BERECHTIGUNG -> R.string.wear_hr_error_permission
                        BleHeartRateServer.FehlerTyp.ADVERTISING_FEHLER -> R.string.wear_hr_error_advertising
                    }
                    scheitere(localized().getString(stringId))
                }
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!gehInDenVordergrund()) {
                    HeartRateBroadcastStatus.setzeFehler(
                        localized().getString(R.string.wear_hr_error_foreground_service),
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!aktiv) {
                    aktiv = true
                    startJob = scope.launch { starteSenden() }
                }
            }

            ACTION_STOP -> beendeUndSchliesse(fehlerMeldung = null)

            else -> if (!aktiv) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        bereinigeRessourcen()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun starteSenden() {
        letzteHfBpm = null
        sensorKontakt = null
        HeartRateBroadcastStatus.zuruecksetzen()
        HeartRateBroadcastStatus.setzePhase(HeartRateBroadcastStatus.Phase.STARTET)

        registriereBluetoothReceiver()
        halteeWakeLock()

        val sensorBereit = sensorSource.starte { bpm, kontakt ->
            if (!aktiv) return@starte
            if (bpm != null) {
                letzteHfBpm = bpm
            } else if (kontakt == false) {
                letzteHfBpm = null
            }
            sensorKontakt = kontakt
            HeartRateBroadcastStatus.setzeMesswert(letzteHfBpm, sensorKontakt)
        }
        if (!aktiv) return
        if (!sensorBereit) {
            scheitere(localized().getString(R.string.wear_hr_error_no_sensor))
            return
        }

        if (!bleServer.starte()) {
            return
        }

        starteTicker()
    }

    /**
     * Sendet jede Sekunde den letzten gueltigen Puls per BLE, auch wenn der
     * optische Sensor bei konstantem Puls gerade kein neues Event liefert.
     */
    private fun starteTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var takt = 0
            while (isActive && aktiv) {
                sendeAktuellenPuls()
                takt++
                if (takt % BENACHRICHTIGUNG_ALLE_S == 0) {
                    aktualisiereBenachrichtigung()
                }
                delay(SENDE_TAKT_MS)
            }
        }
    }

    private fun sendeAktuellenPuls() {
        val bpm = letzteHfBpm
        val kontakt = sensorKontakt
        when {
            bpm != null && kontakt != false -> bleServer.sendePuls(bpm, kontakt)
            kontakt == false -> bleServer.sendePuls(0, false)
        }
    }

    private fun scheitere(meldung: String) {
        beendeUndSchliesse(fehlerMeldung = meldung)
    }

    private fun beendeUndSchliesse(fehlerMeldung: String?) {
        bereinigeRessourcen()
        if (fehlerMeldung != null) {
            HeartRateBroadcastStatus.setzeFehler(fehlerMeldung)
        } else {
            HeartRateBroadcastStatus.zuruecksetzen()
            HeartRateBroadcastStatus.setzePhase(HeartRateBroadcastStatus.Phase.INAKTIV)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun bereinigeRessourcen() {
        aktiv = false
        startJob?.cancel()
        startJob = null
        tickerJob?.cancel()
        tickerJob = null
        runCatching { sensorSource.stoppe() }
        runCatching { bleServer.stoppe() }
        entferneBluetoothReceiver()
        gibWakeLockFrei()
    }

    private fun registriereBluetoothReceiver() {
        if (btReceiverRegistriert) return
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        btReceiverRegistriert = true
    }

    private fun entferneBluetoothReceiver() {
        if (!btReceiverRegistriert) return
        runCatching { unregisterReceiver(bluetoothReceiver) }
        btReceiverRegistriert = false
    }

    private val resLock = Any()

    private fun halteeWakeLock() {
        synchronized(resLock) {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(MAX_WAKELOCK_MS)
            }
        }
    }

    private fun gibWakeLockFrei() {
        synchronized(resLock) {
            wakeLock?.let { wl ->
                if (wl.isHeld) runCatching { wl.release() }
            }
            wakeLock = null
        }
    }

    // --- Vordergrund + Ongoing Activity --------------------------------------

    private fun gehInDenVordergrund(): Boolean = try {
        val typ = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, baueBenachrichtigung(), typ)
        true
    } catch (_: Exception) {
        false
    }

    private fun aktualisiereBenachrichtigung() {
        if (!aktiv) return
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, baueBenachrichtigung())
    }

    private fun baueBenachrichtigung(): Notification {
        val tippIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val texte = localized()
        val bpm = letzteHfBpm
        val text = if (bpm != null) {
            texte.getString(R.string.wear_hr_notification_bpm, bpm)
        } else {
            texte.getString(R.string.wear_hr_notification_waiting)
        }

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
        val texte = localized()
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                texte.getString(R.string.wear_hr_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = texte.getString(R.string.wear_hr_channel_description)
            },
        )
    }

    companion object {
        const val ACTION_START = "de.trailscape.wear.HR_BROADCAST_START"
        const val ACTION_STOP = "de.trailscape.wear.HR_BROADCAST_STOP"

        private const val CHANNEL_ID = "hr_broadcast"
        private const val NOTIFICATION_ID = 2
        private const val SENDE_TAKT_MS = 1_000L
        private const val BENACHRICHTIGUNG_ALLE_S = 5
        private const val WAKELOCK_TAG = "trailscape:hr_broadcast"
        private const val MAX_WAKELOCK_MS = 6 * 60 * 60 * 1000L
    }
}

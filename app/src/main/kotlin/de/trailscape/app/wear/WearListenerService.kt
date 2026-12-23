package de.trailscape.app.wear

import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import de.trailscape.app.data.AppServices
import de.trailscape.app.record.RecordingRepository
import de.trailscape.core.Befehl
import de.trailscape.core.DiagEvent
import de.trailscape.core.DiagLog
import de.trailscape.core.PFAD_BEFEHL_AN_TELEFON
import de.trailscape.core.PFAD_SENSOR
import de.trailscape.core.PFAD_WEAR_RIDE_ACK
import de.trailscape.core.PFAD_WEAR_RIDE_PREFIX
import de.trailscape.core.WEAR_RIDE_ASSET_KEY
import de.trailscape.core.dekodiereBefehl
import de.trailscape.core.dekodiereSensorBatch
import de.trailscape.core.dekodiereWearRide
import de.trailscape.core.kodiereWearRideAck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Empfangsseite der Handy-Bruecke: nimmt entgegen, was die Uhr ueber die
 * Wear-OS-Datenschicht schickt ([PFAD_SENSOR], [PFAD_BEFEHL_AN_TELEFON]).
 *
 * Registriert ueber den Intent-Filter `com.google.android.gms.wearable.BIND_LISTENER`
 * im Manifest (siehe dort) — Play Services erzeugt und bindet diese
 * Service-Instanz bei Bedarf selbst, auch wenn `:app` gerade nicht laeuft.
 * Genau deshalb enthaelt diese Klasse selbst KEINEN Zustand: Jede Instanz ist
 * kurzlebig und kann jederzeit neu erzeugt werden. Der einzige geteilte
 * Anlaufpunkt fuer das, was hier ankommt, ist [RecordingRepository]
 * (Sensorproben, Herzfrequenz) bzw. direkt [RecordingRepository]s
 * Start/Pause/Weiter/Stop-Kommandos (Befehle der Uhr).
 *
 * Kaputte oder unbekannte Nachrichten werden verworfen, nicht durchgereicht:
 * `dekodiereSensorBatch`/`dekodiereBefehl` werfen bei ungueltigem JSON
 * absichtlich ungeschuetzt (siehe `WearProtocol.kt`) — diese Klasse ist der
 * Rand des Systems, an dem eine kaputte Bluetooth-Uebertragung nicht die App
 * mitreissen darf.
 */
class WearListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        WearBridge.attach(this)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            PFAD_SENSOR -> verarbeiteSensorBatch(messageEvent.data)
            PFAD_BEFEHL_AN_TELEFON -> verarbeiteBefehl(messageEvent.data)
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val item = event.dataItem
            val path = item.uri.path ?: continue
            if (!path.startsWith(PFAD_WEAR_RIDE_PREFIX)) continue
            val asset = runCatching {
                DataMapItem.fromDataItem(item).dataMap.getAsset(WEAR_RIDE_ASSET_KEY)
            }.getOrNull() ?: continue
            val sourceNodeId = item.uri.host
            scope.launch {
                verarbeiteStandaloneTour(asset, sourceNodeId)
            }
        }
    }

    private fun verarbeiteStandaloneTour(
        asset: Asset,
        sourceNodeId: String?,
    ) {
        try {
            val fd = Tasks.await(Wearable.getDataClient(applicationContext).getFdForAsset(asset))
            val bytes = fd.inputStream.use { it.readBytes() }
            val ride = dekodiereWearRide(bytes)
            AppServices.init(applicationContext)
            // Auch eine verworfene Tour wird bestaetigt, sonst schickte die Uhr sie ewig.
            WearTourEingang.shared.nimmAuf(ride, AppServices.rideStorage, AppServices.tombstoneStore) {
                WearTourEingang.hatSpuren(applicationContext, it)
            }
            if (!sourceNodeId.isNullOrBlank()) {
                runCatching {
                    Tasks.await(
                        Wearable.getMessageClient(applicationContext)
                            .sendMessage(sourceNodeId, PFAD_WEAR_RIDE_ACK, kodiereWearRideAck(ride.id)),
                    )
                }
            }
        } catch (e: Exception) {
            DiagLog.shared.log(DiagEvent.WEAR_BAD_SENSOR_PACKET, error = e)
        }
    }

    private fun verarbeiteSensorBatch(bytes: ByteArray) {
        val batch = try {
            dekodiereSensorBatch(bytes)
        } catch (e: Exception) {
            DiagLog.shared.log(DiagEvent.WEAR_BAD_SENSOR_PACKET, error = e)
            return
        }
        WearBridge.merkeUhrNachricht()
        batch.samples.forEach { RecordingRepository.offerWatchSample(it) }
    }

    /**
     * Setzt einen Befehl der Uhr eins zu eins auf die bestehenden
     * [RecordingRepository]-Kommandos um — denselben Weg, den auch die
     * Notification-Aktionen und die Compose-Oberflaeche nehmen. Ein
     * fehlerhafter START (fehlende Berechtigung, Standort aus) bricht hier
     * nichts ab: `RecordingRepository.start` startet defensiv einen
     * Vordergrunddienst, der sich bei fehlender Berechtigung selbst mit
     * `laeuft=false` zurueckmeldet (siehe `RecordingService.enterForeground`)
     * statt abzustuerzen — die naechste Aufzeichnungszustand-Meldung an die
     * Uhr traegt das dann von selbst nach.
     */
    private fun verarbeiteBefehl(bytes: ByteArray) {
        val befehl = try {
            dekodiereBefehl(bytes)
        } catch (e: Exception) {
            DiagLog.shared.log(DiagEvent.WEAR_BAD_COMMAND, error = e)
            return
        }
        WearBridge.merkeUhrNachricht()
        when (befehl.cmd) {
            Befehl.START -> RecordingRepository.start(applicationContext)
            Befehl.PAUSE -> RecordingRepository.pause()
            Befehl.WEITER -> RecordingRepository.resume()
            Befehl.STOPP -> {
                WearBridge.merkeUhrStopp()
                RecordingRepository.stop()
            }
        }
    }
}

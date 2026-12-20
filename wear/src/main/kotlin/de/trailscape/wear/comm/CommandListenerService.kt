package de.trailscape.wear.comm

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import de.trailscape.core.PFAD_ABSCHLUSS
import de.trailscape.core.PFAD_BEFEHL_AN_UHR
import de.trailscape.core.PFAD_WEAR_RIDE_ACK
import de.trailscape.core.PFAD_ZUSTAND
import de.trailscape.core.dekodiereAbschlussInfo
import de.trailscape.core.dekodiereAufzeichnungsZustand
import de.trailscape.core.dekodiereBefehl
import de.trailscape.core.dekodiereWearRideAck
import de.trailscape.wear.record.RecordingStatus
import de.trailscape.wear.record.WearRideStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Empfaengt, was das Telefon an die Uhr schickt: Steuerbefehle
 * ([PFAD_BEFEHL_AN_UHR] — Start/Pause/Weiter/Stopp) und den Anzeigezustand
 * ([PFAD_ZUSTAND] — Dauer/Distanz/HF, waehrend die Aufzeichnung auf dem
 * Telefon laeuft) sowie nach einer gespeicherten Tour deren Highlights
 * ([PFAD_ABSCHLUSS], im Manifest mit eigenem Intent-Filter). Ein unbekannter
 * Pfad einer neueren `:app` laeuft ohne Wirkung durch das `when`.
 *
 * Im Manifest deklariert, nicht nur zur Laufzeit registriert: Nur so startet
 * das System diesen Dienst zuverlaessig, wenn eine Nachricht ankommt, waehrend
 * auf der Uhr gerade keine Activity offen ist — ein "Pause" vom Telefon aus
 * darf nicht verlorengehen, nur weil niemand gerade auf die Uhr schaut.
 *
 * ## Warum hier abgefangen wird, obwohl `dekodiere*` bewusst ungeschuetzt wirft
 * [de.trailscape.core.dekodiereBefehl]/[de.trailscape.core.dekodiereAufzeichnungsZustand]
 * werfen absichtlich ungeschuetzt (siehe WearProtocol.kt) — das ist richtig
 * fuer einen expliziten Aufruf wie in `SyncClient.kt`, wo eine Nutzerin einen
 * Fehler sehen und reagieren kann. Hier ist der Aufrufer aber das System
 * selbst, ausgeloest ohne jede Nutzerinteraktion: Eine kaputte oder von einer
 * neueren `:app`-Version stammende Nutzlast wuerde sonst bei JEDER weiteren
 * Nachricht denselben Absturz wiederholen. Deshalb genau an dieser
 * Systemgrenze faengt der Aufrufer ab, statt den Fehler weiterzureichen.
 */
class CommandListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onMessageReceived(event: MessageEvent) {
        runCatching {
            when (event.path) {
                PFAD_BEFEHL_AN_UHR ->
                    RecordingStatus.wendeFerncodeAn(applicationContext, dekodiereBefehl(event.data))

                PFAD_ZUSTAND ->
                    RecordingStatus.wendeTelefonZustandAn(dekodiereAufzeichnungsZustand(event.data))

                // Tolerant: eine kaputte Nutzlast ergibt `null` und wird verworfen.
                PFAD_ABSCHLUSS ->
                    dekodiereAbschlussInfo(event.data)?.let(RecordingStatus::wendeAbschlussAn)

                PFAD_WEAR_RIDE_ACK -> {
                    val rideId = dekodiereWearRideAck(event.data)
                    // Persist ACK synchronously so service teardown cannot drop it.
                    WearRideStore.instance(applicationContext).markSynced(rideId)
                    scope.launch { WearRideSync.entferneDataItem(applicationContext, rideId) }
                }
            }
        }
    }
}

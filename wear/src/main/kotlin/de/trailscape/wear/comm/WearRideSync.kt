package de.trailscape.wear.comm

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import de.trailscape.core.Ride
import de.trailscape.core.WEAR_RIDE_ASSET_KEY
import de.trailscape.core.kodiereWearRide
import de.trailscape.core.wearRideDataPath
import de.trailscape.wear.record.WearRideStore
import kotlinx.coroutines.tasks.await

/**
 * Synchronisiert eigenstaendig auf der Uhr gespeicherte Touren ueber den
 * Wear-Data-Layer (`DataClient` + `Asset`) zum gekoppelten Telefon.
 *
 * Warum `DataClient` + `Asset` statt `MessageClient`:
 *  * `MessageClient` hat eine Nutzlastgrenze (~100 KB) und geht bei fehlender
 *    Verbindung verloren.
 *  * `DataClient` + `Asset` uebertraegt auch lange 4-Stunden-GPS-Touren
 *    zuverlaessig, komprimiert automatisch und liefert sie nach, sobald Uhr
 *    und Telefon sich wieder sehen.
 *  * Nach Empfangsbestaetigung ([de.trailscape.core.PFAD_WEAR_RIDE_ACK]) wird
 *    das DataItem per [entferneDataItem] wieder bereinigt.
 */
internal object WearRideSync {

    /**
     * Stellt alle noch ungesyncten Standalone-Touren fuer das Telefon bereit.
     * Liefert die Anzahl der erfolgreich in den Data Layer eingereihten Touren.
     */
    suspend fun synchronisiereAlle(context: Context): Int {
        val app = context.applicationContext
        val store = WearRideStore.instance(app)
        val offen = store.unsyncedRides()
        if (offen.isEmpty()) return 0

        var gesendet = 0
        for (ride in offen) {
            if (sendeTour(app, ride)) {
                gesendet++
            }
        }
        return gesendet
    }

    /** Reicht eine einzelne [Ride] als DataItem-Asset ein. */
    suspend fun sendeTour(context: Context, ride: Ride): Boolean = try {
        val bytes = kodiereWearRide(ride)
        val req = PutDataMapRequest.create(wearRideDataPath(ride.id)).apply {
            dataMap.putString("rideId", ride.id)
            dataMap.putLong("createdAt", ride.createdAt)
            dataMap.putLong("syncAttemptMs", System.currentTimeMillis())
            dataMap.putAsset(WEAR_RIDE_ASSET_KEY, Asset.createFromBytes(bytes))
        }.asPutDataRequest().setUrgent()

        Wearable.getDataClient(context.applicationContext)
            .putDataItem(req)
            .await()
        true
    } catch (_: Exception) {
        false
    }

    /** Markiert [rideId] lokal als synchronisiert und raeumt das DataItem im Data Layer auf. */
    suspend fun bestaetigeEmpfang(context: Context, rideId: String) {
        val app = context.applicationContext
        WearRideStore.instance(app).markSynced(rideId)
        entferneDataItem(app, rideId)
    }

    internal suspend fun entferneDataItem(context: Context, rideId: String) {
        runCatching {
            val uri = Uri.Builder()
                .scheme("wear")
                .path(wearRideDataPath(rideId))
                .build()
            Wearable.getDataClient(context.applicationContext)
                .deleteDataItems(uri)
                .await()
        }
    }
}

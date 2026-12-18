package de.trailscape.app.data

import android.content.Context
import de.trailscape.core.BikeGear
import de.trailscape.core.GearTracking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Metadaten je Tour, die lokal neben der Aufzeichnung gespeichert werden
 * (ohne das bestehende `Ride`-JSON-Schema zu brechen):
 *  * gefuehlte Anstrengung (`rpe`: 1..10)
 *  * Tour-Notizen (`notes`)
 *  * zugeordnetes Fahrrad (`bikeId`)
 */
data class RideMeta(
    val rpe: Int? = null,
    val notes: String = "",
    val bikeId: String? = null,
)

/**
 * Persistenz fuer Raeder/Verschleiss ([BikeGear]) sowie Tour-Metadaten (RPE,
 * Notizen, Rad-Zuordnung).
 */
class GearAndNotesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadBikes(): List<BikeGear> {
        val raw = prefs.getString(KEY_BIKES, null) ?: return emptyList()
        return GearTracking.decodeBikes(raw)
    }

    fun saveBikes(bikes: List<BikeGear>) {
        prefs.edit().putString(KEY_BIKES, GearTracking.encodeBikes(bikes)).apply()
    }

    fun loadRideMeta(rideId: String): RideMeta {
        val raw = prefs.getString("$KEY_META_PREFIX$rideId", null) ?: return RideMeta()
        return runCatching {
            val obj = Json.parseToJsonElement(raw) as? JsonObject ?: return RideMeta()
            RideMeta(
                rpe = (obj["rpe"] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull?.coerceIn(1, 10),
                notes = (obj["notes"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty(),
                bikeId = (obj["bikeId"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            )
        }.getOrDefault(RideMeta())
    }

    fun saveRideMeta(rideId: String, meta: RideMeta) {
        val key = "$KEY_META_PREFIX$rideId"
        if (meta.rpe == null && meta.notes.isBlank() && meta.bikeId.isNullOrBlank()) {
            prefs.edit().remove(key).apply()
            return
        }
        val obj = buildJsonObject {
            meta.rpe?.let { put("rpe", it.coerceIn(1, 10)) }
            if (meta.notes.isNotBlank()) put("notes", meta.notes)
            meta.bikeId?.let { put("bikeId", it) }
        }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    fun allBikeAssignments(): Map<String, String> {
        val out = HashMap<String, String>()
        for ((k, v) in prefs.all) {
            if (!k.startsWith(KEY_META_PREFIX) || v !is String) continue
            val rideId = k.removePrefix(KEY_META_PREFIX)
            val obj = runCatching { Json.parseToJsonElement(v) as? JsonObject }.getOrNull() ?: continue
            val bikeId = (obj["bikeId"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: continue
            out[rideId] = bikeId
        }
        return out
    }

    companion object {
        private const val PREFS_NAME = "trailscape.gear_and_notes"
        private const val KEY_BIKES = "bikes_v1"
        private const val KEY_META_PREFIX = "meta_"
    }
}

package de.trailscape.app.data

import android.content.Context
import de.trailscape.core.BikeGear
import de.trailscape.core.GearTracking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Metadaten je Tour; liegt in `:core`, weil auch das Backup sie schreibt. */
typealias RideMeta = de.trailscape.core.RideMeta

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
        return RideMeta.fromJson(runCatching { Json.parseToJsonElement(raw) }.getOrNull())
    }

    fun saveRideMeta(rideId: String, meta: RideMeta) {
        val key = "$KEY_META_PREFIX$rideId"
        if (meta.isEmpty) {
            prefs.edit().remove(key).apply()
            return
        }
        prefs.edit().putString(key, meta.toJson().toString()).apply()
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

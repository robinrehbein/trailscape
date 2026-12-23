package de.trailscape.core

import de.trailscape.core.indoor.CustomWorkout
import de.trailscape.core.indoor.CustomWorkoutCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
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
) {
    val isEmpty: Boolean get() = rpe == null && notes.isBlank() && bikeId.isNullOrBlank()

    fun toJson(): JsonObject = buildJsonObject {
        rpe?.let { put("rpe", it.coerceIn(1, 10)) }
        if (notes.isNotBlank()) put("notes", notes)
        bikeId?.takeIf { it.isNotBlank() }?.let { put("bikeId", it) }
    }

    /** Fuellt nur, was hier fehlt, aus [other] — Vorhandenes gewinnt immer. */
    fun filledFrom(other: RideMeta): RideMeta = RideMeta(
        rpe = rpe ?: other.rpe,
        notes = notes.ifBlank { other.notes },
        bikeId = bikeId?.takeIf { it.isNotBlank() } ?: other.bikeId,
    )

    companion object {
        /** Tolerant: Fehlendes oder Unlesbares bleibt leer. */
        fun fromJson(element: JsonElement?): RideMeta {
            val obj = element as? JsonObject ?: return RideMeta()
            fun text(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            return RideMeta(
                rpe = (obj["rpe"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, 10),
                notes = text("notes").orEmpty(),
                bikeId = text("bikeId")?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * Die Teile der Sicherung, die weder Tour noch Profil sind und nur auf diesem
 * Geraet liegen: Raeder samt Verschleiss, Notizen/Anstrengung/Rad je Tour,
 * eigene Workouts und der Spielstand.
 *
 * Im Backup vier optionale Felder (`bikes`, `rideMeta`, `customWorkouts`, `game`),
 * geschrieben nur, wenn sie etwas enthalten. Rein additiv wie `yearGoal`:
 * aeltere App-Versionen ueberlesen sie, alte Backups haben sie nicht.
 */
data class BackupExtras(
    val bikes: List<BikeGear> = emptyList(),
    /** Tour-ID → Metadaten. */
    val rideMeta: Map<String, RideMeta> = emptyMap(),
    val customWorkouts: List<CustomWorkout> = emptyList(),
    /** XP, Drops, Quests und Shop-Teile; zusammengefuehrt mit [GameProgress.mergedWith]. */
    val game: GameProgress = GameProgress(),
) {
    internal fun writeTo(builder: JsonObjectBuilder) {
        if (bikes.isNotEmpty()) {
            builder.put("bikes", Json.parseToJsonElement(GearTracking.encodeBikes(bikes)))
        }
        val meta = rideMeta.filterValues { !it.isEmpty }
        if (meta.isNotEmpty()) {
            builder.put("rideMeta", JsonObject(meta.mapValues { it.value.toJson() }))
        }
        if (customWorkouts.isNotEmpty()) {
            builder.put("customWorkouts", Json.parseToJsonElement(CustomWorkoutCodec.encodeList(customWorkouts)))
        }
        if (game != GameProgress()) builder.put("game", game.toJson())
    }

    companion object {
        internal val keys = setOf("bikes", "rideMeta", "customWorkouts", "game")

        /** Tolerant gelesen: ein kaputter Eintrag fehlt, macht aber nie das Backup ungueltig. */
        internal fun fromHead(head: Map<String, JsonElement>): BackupExtras = BackupExtras(
            bikes = (head["bikes"] as? JsonArray).orEmpty().flatMap { entry ->
                // Einzeln, damit ein Rad mit unerwarteten Feldern nicht alle mitreisst.
                runCatching { GearTracking.decodeBikes("[$entry]") }.getOrDefault(emptyList())
            },
            rideMeta = (head["rideMeta"] as? JsonObject).orEmpty()
                .mapValues { RideMeta.fromJson(it.value) }
                .filterValues { !it.isEmpty },
            customWorkouts = head["customWorkouts"]
                ?.let { runCatching { CustomWorkoutCodec.decodeList(it.toString()) }.getOrNull() }
                .orEmpty(),
            game = GameProgress.fromJson(head["game"]),
        )
    }
}

/**
 * Fuehrt Raeder aus einem Backup mit den vorhandenen zusammen: Ein Rad mit
 * bekannter ID bleibt, wie es hier ist, nur unbekannte kommen dazu.
 *
 * Gibt es hier schon ein Standardrad fuer draussen bzw. drinnen, verliert ein
 * dazukommendes diese Rolle — sonst zaehlte jede nicht zugeordnete Tour auf
 * zwei Raeder ([GearTracking.totalKmForBike]).
 */
fun mergeBikes(local: List<BikeGear>, backup: List<BikeGear>): List<BikeGear> {
    val merged = local.toMutableList()
    for (bike in backup) {
        if (merged.any { it.id == bike.id }) continue
        merged += bike.copy(
            isDefaultOutdoor = bike.isDefaultOutdoor && merged.none { it.isDefaultOutdoor },
            isDefaultIndoor = bike.isDefaultIndoor && merged.none { it.isDefaultIndoor },
        )
    }
    return merged
}

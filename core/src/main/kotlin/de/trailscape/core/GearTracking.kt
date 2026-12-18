package de.trailscape.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * # Raeder & Komponenten-Verschleiss (Vorbild Strava Gear)
 *
 * Verwaltet echte Fahrraeder (Rennrad, Gravel, MTB, Indoor) sowie
 * Verschleissteile (Kette, Reifen, Bremsbelaege, Kassette) mit
 * Kilometerstand und Wartungshinweisen.
 */
enum class BikeType {
    ROAD,
    GRAVEL,
    MTB,
    INDOOR,
    COMMUTER,
}

enum class ComponentKind(val defaultIntervalKm: Double) {
    CHAIN(3000.0),
    TIRES(4500.0),
    BRAKE_PADS(3500.0),
    CASSETTE(9000.0),
    BOTTOM_BRACKET(12000.0),
    BAR_TAPE(5000.0),
}

data class BikeComponent(
    val id: String,
    val kind: ComponentKind,
    val name: String,
    val installedAtBikeKm: Double = 0.0,
    val serviceIntervalKm: Double = kind.defaultIntervalKm,
    val installedAtEpochMs: Long = 0L,
) {
    fun usedKm(bikeTotalKm: Double): Double {
        if (!bikeTotalKm.isFinite() || !installedAtBikeKm.isFinite()) return 0.0
        return (bikeTotalKm - installedAtBikeKm).coerceAtLeast(0.0)
    }
    fun wearFraction(bikeTotalKm: Double): Double =
        if (serviceIntervalKm.isFinite() && serviceIntervalKm > 0.0) {
            (usedKm(bikeTotalKm) / serviceIntervalKm).coerceAtLeast(0.0)
        } else {
            0.0
        }
    fun wearPercent(bikeTotalKm: Double): Int {
        val frac = wearFraction(bikeTotalKm)
        return if (frac.isFinite()) (frac * 100.0).coerceAtMost(99_999.0).roundToInt() else 0
    }
    fun needsService(bikeTotalKm: Double): Boolean = wearFraction(bikeTotalKm) >= 0.85
}

data class BikeGear(
    val id: String,
    val name: String,
    val type: BikeType,
    val weightKg: Double = 8.5,
    val initialKm: Double = 0.0,
    val isDefaultOutdoor: Boolean = false,
    val isDefaultIndoor: Boolean = false,
    val components: List<BikeComponent> = defaultComponents(),
) {
    companion object {
        fun defaultComponents(): List<BikeComponent> = listOf(
            BikeComponent("comp_chain", ComponentKind.CHAIN, "Kette / Chain"),
            BikeComponent("comp_tires", ComponentKind.TIRES, "Reifen / Tires"),
            BikeComponent("comp_pads", ComponentKind.BRAKE_PADS, "Bremsbelaege / Brake Pads"),
            BikeComponent("comp_cassette", ComponentKind.CASSETTE, "Kassette / Cassette"),
        )
    }
}

object GearTracking {
    /**
     * Berechnet den Gesamtkilometerstand eines Rades aus [BikeGear.initialKm]
     * plus allen zugeordneten Touren (explizit ueber [rideBikeMap] oder ueber
     * die Standard-Zuordnung fuer Outdoor/Indoor).
     */
    fun totalKmForBike(
        bike: BikeGear,
        rides: List<RideInfo>,
        rideBikeMap: Map<String, String> = emptyMap(),
    ): Double {
        var sum = if (bike.initialKm.isFinite()) bike.initialKm.coerceAtLeast(0.0) else 0.0
        for (ride in rides) {
            if (ride.planned) continue
            val assigned = rideBikeMap[ride.id]
            val matches = when {
                assigned != null -> assigned == bike.id
                ride.indoor -> bike.isDefaultIndoor
                else -> bike.isDefaultOutdoor
            }
            if (matches && ride.stats.distanceKm.isFinite()) sum += ride.stats.distanceKm.coerceAtLeast(0.0)
        }
        return if (sum.isFinite()) (sum * 10.0).roundToInt() / 10.0 else 0.0
    }

    fun encodeBikes(bikes: List<BikeGear>): String = buildJsonArray {
        for (b in bikes) {
            add(
                buildJsonObject {
                    put("id", b.id)
                    put("name", b.name)
                    put("type", b.type.name)
                    put("weightKg", b.weightKg)
                    put("initialKm", b.initialKm)
                    put("defaultOutdoor", b.isDefaultOutdoor)
                    put("defaultIndoor", b.isDefaultIndoor)
                    put(
                        "components",
                        buildJsonArray {
                            for (c in b.components) {
                                add(
                                    buildJsonObject {
                                        put("id", c.id)
                                        put("kind", c.kind.name)
                                        put("name", c.name)
                                        put("installedAtBikeKm", c.installedAtBikeKm)
                                        put("serviceIntervalKm", c.serviceIntervalKm)
                                        put("installedAtEpochMs", c.installedAtEpochMs)
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }.toString()

    fun decodeBikes(jsonText: String): List<BikeGear> {
        if (jsonText.isBlank()) return emptyList()
        val arr = runCatching { Json.parseToJsonElement(jsonText).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val type = o["type"]?.jsonPrimitive?.content
                ?.let { runCatching { BikeType.valueOf(it) }.getOrNull() }
                ?: BikeType.GRAVEL
            val comps = (o["components"] as? JsonArray)?.mapNotNull { ce ->
                val co = ce as? JsonObject ?: return@mapNotNull null
                val cid = co["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val kind = co["kind"]?.jsonPrimitive?.content
                    ?.let { runCatching { ComponentKind.valueOf(it) }.getOrNull() }
                    ?: ComponentKind.CHAIN
                BikeComponent(
                    id = cid,
                    kind = kind,
                    name = co["name"]?.jsonPrimitive?.content ?: kind.name,
                    installedAtBikeKm = co["installedAtBikeKm"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    serviceIntervalKm = co["serviceIntervalKm"]?.jsonPrimitive?.doubleOrNull ?: kind.defaultIntervalKm,
                    installedAtEpochMs = co["installedAtEpochMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            } ?: BikeGear.defaultComponents()
            BikeGear(
                id = id,
                name = name,
                type = type,
                weightKg = o["weightKg"]?.jsonPrimitive?.doubleOrNull ?: 8.5,
                initialKm = o["initialKm"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                isDefaultOutdoor = o["defaultOutdoor"]?.jsonPrimitive?.booleanOrNull ?: false,
                isDefaultIndoor = o["defaultIndoor"]?.jsonPrimitive?.booleanOrNull ?: false,
                components = comps,
            )
        }
    }
}

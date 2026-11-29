package de.trailscape.core.garage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * # Aussehen von Fahrer und Rad („Garage", docs/indoor/garage.md)
 *
 * Rein kosmetisch: nichts hier beruehrt Physik, Leistung oder Vergleiche
 * (`RiderSetup` bleibt davon unabhaengig). Farben sind sRGB `0xRRGGBB`, der
 * Hautton ist ein Index in [GaragePalettes.SKIN].
 *
 * **Format** (klein, formatstabil, ohne Freitext — kein Name, kein Bild):
 *
 * ```json
 * {"v":1,"body":{"skin":2},
 *  "kit":{"jersey":"#D8432C","jerseyAccent":"#F1EEE8","pattern":"band","bibs":"#25262B","shoes":"#F1EEE8","helmet":"#F1EEE8"},
 *  "bike":{"frame":"#1F6272","frameAccent":"#F1EEE8","barTape":"#25262B"}}
 * ```
 *
 * Erweiterungen fuer reale Raeder, Lackierungen, Helm-/Laufradstile und
 * Anbauteile werden als optionale Schluessel in `kit` und `bike` nur dann
 * geschrieben, wenn sie von der Vorgabe abweichen — so bleibt das
 * v1-Format fuer Standard-Avatare Byte fuer Byte erhalten.
 */
data class RiderAvatar(
    val skin: Int = DEFAULT_SKIN,
    val jersey: Int = 0xD8432C,
    val jerseyAccent: Int = 0xF1EEE8,
    val pattern: JerseyPattern = JerseyPattern.BAND,
    val bibs: Int = 0x25262B,
    val shoes: Int = 0xF1EEE8,
    val helmet: Int = 0xF1EEE8,
    val frame: Int = 0x1F6272,
    val frameAccent: Int = 0xF1EEE8,
    val barTape: Int = 0x25262B,
    val bikeModelId: String = DEFAULT_BIKE_MODEL_ID,
    val framePattern: FramePattern = FramePattern.SOLID,
    val helmetModelId: String = DEFAULT_HELMET_MODEL_ID,
    val helmetStyle: HelmetStyle = HelmetStyle.ROAD,
    val jerseyModelId: String = DEFAULT_JERSEY_MODEL_ID,
    val wheelStyle: WheelStyle = WheelStyle.ROAD_35,
    val accessories: Set<BikeAccessory> = emptySet(),
) {
    /** Bequemer Alias fuer die sekundaere Rahmenfarbe. */
    val frameAccentHex: Int get() = frameAccent

    /** Bequemer Alias fuer die sekundaere Trikotfarbe. */
    val jerseyAccentHex: Int get() = jerseyAccent

    /** Bequemer Alias fuer das Trikotmuster. */
    val jerseyPattern: JerseyPattern get() = pattern

    init {
        require(skin in GaragePalettes.SKIN.indices) { "Hautton $skin ausserhalb der Palette" }
        for (c in listOf(jersey, jerseyAccent, bibs, shoes, helmet, frame, frameAccent, barTape)) {
            require(c in 0..0xFFFFFF) { "Farbe ${c.toString(16)} ist kein sRGB-Wert" }
        }
        require(bikeModelId.isNotBlank()) { "bikeModelId darf nicht leer sein" }
        require(helmetModelId.isNotBlank()) { "helmetModelId darf nicht leer sein" }
        require(jerseyModelId.isNotBlank()) { "jerseyModelId darf nicht leer sein" }
    }

    /** Schaltet ein Anbauteil unveraenderlich um. */
    fun toggleAccessory(accessory: BikeAccessory): RiderAvatar =
        copy(accessories = if (accessory in accessories) accessories - accessory else accessories + accessory)

    /** Das JSON-Objekt (fuer das Backup). Feste Reihenfolge der Schluessel. */
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("v", FORMAT_VERSION)
        put("body", buildJsonObject { put("skin", skin) })
        put(
            "kit",
            buildJsonObject {
                put("jersey", hex(jersey))
                put("jerseyAccent", hex(jerseyAccent))
                put("pattern", pattern.id)
                put("bibs", hex(bibs))
                put("shoes", hex(shoes))
                put("helmet", hex(helmet))
                if (helmetModelId != DEFAULT_HELMET_MODEL_ID) put("helmetModel", helmetModelId)
                if (helmetStyle != HelmetStyle.ROAD) put("helmetStyle", helmetStyle.id)
                if (jerseyModelId != DEFAULT_JERSEY_MODEL_ID) put("jerseyModel", jerseyModelId)
            },
        )
        put(
            "bike",
            buildJsonObject {
                put("frame", hex(frame))
                put("frameAccent", hex(frameAccent))
                put("barTape", hex(barTape))
                if (bikeModelId != DEFAULT_BIKE_MODEL_ID) put("model", bikeModelId)
                if (framePattern != FramePattern.SOLID) put("framePattern", framePattern.id)
                if (wheelStyle != WheelStyle.ROAD_35) put("wheels", wheelStyle.id)
                if (accessories.isNotEmpty()) {
                    put(
                        "accessories",
                        buildJsonArray {
                            accessories.sortedBy { it.ordinal }.forEach { add(it.id) }
                        },
                    )
                }
            },
        )
    }

    /** Kompakte Zeichenkette (fuer die Einstellungen); etwa 250 Byte im v1-Standard. */
    fun toJson(): String = toJsonObject().toString()

    companion object {
        const val FORMAT_VERSION = 1

        /** Vorgabe-Hautton (Index), der Ton des bisherigen Fahrermodells. */
        const val DEFAULT_SKIN = 2

        const val DEFAULT_BIKE_MODEL_ID = "classic_road"
        const val DEFAULT_HELMET_MODEL_ID = "classic_road"
        const val DEFAULT_JERSEY_MODEL_ID = "classic_band"

        val DEFAULT = RiderAvatar()

        /** Liest [text]; `null` nur, wenn es gar kein JSON-Objekt ist. Wirft nie. */
        fun parse(text: String?): RiderAvatar? {
            if (text.isNullOrBlank()) return null
            val element = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return null
            return fromJson(element)
        }

        /** Liest ein JSON-Element; `null`, wenn es kein Objekt ist. Wirft nie. */
        fun fromJson(element: JsonElement?): RiderAvatar? {
            val obj = element as? JsonObject ?: return null
            val d = DEFAULT
            val body = obj["body"] as? JsonObject
            val kit = obj["kit"] as? JsonObject
            val bike = obj["bike"] as? JsonObject
            val skin = (body?.get("skin") as? JsonPrimitive)
                ?.takeIf { !it.isString }
                ?.content?.toIntOrNull()
                ?.takeIf { it in GaragePalettes.SKIN.indices }
                ?: d.skin
            val accessories = (bike?.get("accessories") as? JsonArray)
                ?.mapNotNull { el ->
                    (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(BikeAccessory::fromId)
                }
                ?.toSet()
                ?: d.accessories
            return RiderAvatar(
                skin = skin,
                jersey = color(kit, "jersey") ?: d.jersey,
                jerseyAccent = color(kit, "jerseyAccent") ?: d.jerseyAccent,
                pattern = str(kit, "pattern")?.let(JerseyPattern::fromId) ?: d.pattern,
                bibs = color(kit, "bibs") ?: d.bibs,
                shoes = color(kit, "shoes") ?: d.shoes,
                helmet = color(kit, "helmet") ?: d.helmet,
                frame = color(bike, "frame") ?: d.frame,
                frameAccent = color(bike, "frameAccent") ?: d.frameAccent,
                barTape = color(bike, "barTape") ?: d.barTape,
                bikeModelId = str(bike, "model")?.takeIf { it.isNotBlank() } ?: d.bikeModelId,
                framePattern = str(bike, "framePattern")?.let(FramePattern::fromId) ?: d.framePattern,
                helmetModelId = str(kit, "helmetModel")?.takeIf { it.isNotBlank() } ?: d.helmetModelId,
                helmetStyle = str(kit, "helmetStyle")?.let(HelmetStyle::fromId) ?: d.helmetStyle,
                jerseyModelId = str(kit, "jerseyModel")?.takeIf { it.isNotBlank() } ?: d.jerseyModelId,
                wheelStyle = str(bike, "wheels")?.let(WheelStyle::fromId) ?: d.wheelStyle,
                accessories = accessories,
            )
        }

        private val HEX = Regex("^#[0-9A-Fa-f]{6}$")

        private fun str(obj: JsonObject?, key: String): String? {
            val p = obj?.get(key) as? JsonPrimitive ?: return null
            return if (p.isString) p.content else null
        }

        private fun color(obj: JsonObject?, key: String): Int? {
            val s = str(obj, key) ?: return null
            if (!HEX.matches(s)) return null
            return s.substring(1).toInt(16)
        }

        /** `#RRGGBB` in Grossbuchstaben. */
        fun hex(srgb: Int): String = "#" + (srgb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
    }
}

/**
 * Trikotmuster. Ohne Texturen und per Pro-Shader (`gear_livery.gdshader`):
 * Die klassischen Muster teilen die sieben Trikotzonen ([RiderZone]), waehrend die
 * realen Kit-Muster zusaetzlich prozedurale Pro-Grafiken in Godot 3D und Canvas zeichnen.
 */
enum class JerseyPattern(val id: String, val shaderPatternType: Int) {
    /** Einfarbig. */
    SOLID("solid", 0),

    /** Brustband in der Akzentfarbe, dunkle Seitenteile — das bisherige Trikot. */
    BAND("band", 0),

    /** Zweifarbig: oben Akzent, unten Grundfarbe. */
    SPLIT("split", 0),

    /** Farbverlauf von der Grundfarbe unten zur Akzentfarbe oben, in Stufen. */
    FADE("fade", 0),

    /** Quer gestreift. */
    STRIPES("stripes", 0),

    /** Schmaler Pro-Bruststreifen mit feiner Kontrastlinie. */
    PRO_STRIPE("pro_stripe", 2),

    /** Asymmetrischer Diagonal-Block (MAAP-Stil). */
    DIAGONAL_BLOCK("diagonal_block", 5),

    /** Organisches Gravel-Terra-Camo-Muster. */
    TERRA_CAMO("terra_camo", 1),

    /** Nacht-Sichtbarkeit mit Neonband und Reflex-Streifen. */
    HI_VIS_REFLEX("hi_vis_reflex", 6),
    ;

    companion object {
        /** Unbekannte Kennung → `null` (der Aufrufer nimmt die Vorgabe). */
        fun fromId(id: String): JerseyPattern? = entries.firstOrNull { it.id == id }
    }
}

/** Rahmenlackierung fuer den 3D-Livery-Shader (`gear_livery.gdshader`) und den 2D-Fallback. */
enum class FramePattern(val id: String, val shaderPatternType: Int) {
    SOLID("solid", 0),
    TERRA_CAMO("terra_camo", 1),
    RACING_STRIPES("racing_stripes", 2),
    TWO_TONE_FADE("two_tone_fade", 3),
    CARBON_WEAVE("carbon_weave", 4),
    ;

    companion object {
        fun fromId(id: String): FramePattern? = entries.firstOrNull { it.id == id }
    }
}

/** Helmform in 3D und 2D (Strassenhelm, Aero-Schale, Trail mit Visier). */
enum class HelmetStyle(val id: String) {
    ROAD("road"),
    AERO("aero"),
    TRAIL_VISOR("trail_visor"),
    ;

    companion object {
        fun fromId(id: String): HelmetStyle? = entries.firstOrNull { it.id == id }
    }
}

/** Laufradsatz und Reifenprofil in 3D und 2D. */
enum class WheelStyle(val id: String) {
    ROAD_35("road_35"),
    AERO_CARBON_60("aero_carbon_60"),
    GRAVEL_TANWALL("gravel_tanwall"),
    TRAIL_KNOBBY("trail_knobby"),
    ;

    companion object {
        fun fromId(id: String): WheelStyle? = entries.firstOrNull { it.id == id }
    }
}

/** Frei kombinierbare 3D-Anbauteile am Rad. */
enum class BikeAccessory(val id: String) {
    FRAME_BAG("frame_bag"),
    SADDLE_BAG("saddle_bag"),
    DUAL_BOTTLES("dual_bottles"),
    AERO_BARS("aero_bars"),
    RADAR_LIGHT("radar_light"),
    MUDGUARDS("mudguards"),
    ;

    companion object {
        fun fromId(id: String): BikeAccessory? = entries.firstOrNull { it.id == id }
    }
}

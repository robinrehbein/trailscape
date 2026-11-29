package de.trailscape.core.garage

import kotlin.math.round
import kotlin.math.roundToInt

/** Abwärtskompatibler Alias auf [GarageCatalog.BikeSpec]. */
typealias BikeModel = GarageCatalog.BikeSpec

/**
 * Kuratierter Katalog realer Fahrraeder, Helme, Trikot-Kits, Laufradsaetze
 * und kombinierbarer Anbauteile fuer die Trailscape-Garage.
 *
 * Rein kosmetisch — beruehrt keine Physik oder Leistungsberechnung.
 */
object GarageCatalog {

    enum class BikeDiscipline(val id: String) {
        GRAVEL_RACE("gravel_race"),
        AERO_ROAD("aero_road"),
        ROAD_RACE("road_race"),
        GRAVEL("gravel"),
        PRO_ROAD("pro_road"),
        AERO_SPEED("aero_speed"),
        ADVENTURE_GRAVEL("adventure_gravel"),
        TRAIL_GRAVEL("trail_gravel"),
    }

    data class BikeSpec(
        val id: String,
        val brand: String,
        val model: String,
        val edition: String,
        val discipline: BikeDiscipline,
        val frameHex: Int,
        val frameAccentHex: Int,
        val tertiaryHex: Int,
        val barTapeHex: Int,
        val framePattern: FramePattern,
        val wheelStyle: WheelStyle,
        val weightKg: Double = DEFAULT_BIKE_WEIGHT_KG,
        val aeroRating: Int = DEFAULT_AERO_RATING,
        val weightRating: Int = DEFAULT_WEIGHT_RATING,
        val gravelRating: Int = DEFAULT_GRAVEL_RATING,
    ) {
        init {
            require(weightKg > 0.0) { "weightKg muss positiv sein" }
            require(aeroRating in 1..5) { "aeroRating muss in 1..5 liegen" }
            require(weightRating in 1..5) { "weightRating muss in 1..5 liegen" }
            require(gravelRating in 1..5) { "gravelRating muss in 1..5 liegen" }
        }

        val displayName: String get() = "$brand $model"
        val fullDisplayName: String get() = "$brand $model · $edition"
    }

    data class HelmetSpec(
        val id: String,
        val brand: String,
        val model: String,
        val style: HelmetStyle,
        val defaultColorHex: Int,
    ) {
        val displayName: String get() = "$brand $model"
    }

    data class JerseySpec(
        val id: String,
        val brand: String,
        val model: String,
        val pattern: JerseyPattern,
        val baseHex: Int,
        val accentHex: Int,
        val tertiaryHex: Int,
        val bibsHex: Int,
    ) {
        val displayName: String get() = "$brand $model"
    }

    data class WheelSpec(
        val style: WheelStyle,
        val rimDepthMm: Int,
        val tireWidthMm: Int,
        val tanwall: Boolean,
        val weightDeltaKg: Double = 0.0,
        val aeroBonus: Int = 0,
        val gravelBonus: Int = 0,
    )

    data class WheelSpecs(
        val weightDeltaKg: Double,
        val aeroBonus: Int,
        val gravelBonus: Int,
    )

    data class AccessorySpecs(
        val weightDeltaKg: Double,
        val aeroBonus: Int = 0,
        val gravelBonus: Int = 0,
    )

    data class EffectiveBikeSpecs(
        val weightKg: Double,
        val aeroRating: Int,
        val weightRating: Int,
        val gravelRating: Int,
    )

    const val BIANCHI_IMPULSO_PRO_ID = "bianchi_impulso_pro_terra_camo"
    const val DEFAULT_TERRA_CAMO_TERTIARY = 0xB35737
    const val DEFAULT_HI_VIS_REFLEX_TERTIARY = 0xE8EEF2

    private const val DEFAULT_BIKE_WEIGHT_KG = 7.8
    private const val DEFAULT_AERO_RATING = 3
    private const val DEFAULT_WEIGHT_RATING = 3
    private const val DEFAULT_GRAVEL_RATING = 2
    private const val WEIGHT_RATING_STEP_KG = 0.45

    private val DEFAULT_BIKE_SPEC = BikeSpec(
        id = RiderAvatar.DEFAULT_BIKE_MODEL_ID,
        brand = "Trailscape",
        model = "Classic Road",
        edition = "Default",
        discipline = BikeDiscipline.ROAD_RACE,
        frameHex = RiderAvatar.DEFAULT.frame,
        frameAccentHex = RiderAvatar.DEFAULT.frameAccent,
        tertiaryHex = RiderAvatar.DEFAULT.frameAccent,
        barTapeHex = RiderAvatar.DEFAULT.barTape,
        framePattern = FramePattern.SOLID,
        wheelStyle = WheelStyle.ROAD_35,
        weightKg = DEFAULT_BIKE_WEIGHT_KG,
        aeroRating = DEFAULT_AERO_RATING,
        weightRating = DEFAULT_WEIGHT_RATING,
        gravelRating = DEFAULT_GRAVEL_RATING,
    )

    /** 8 ikonische Raeder — angefuehrt vom Bianchi Impulso Pro Terra Camo. */
    val BIKES: List<BikeSpec> = listOf(
        BikeSpec(
            id = BIANCHI_IMPULSO_PRO_ID,
            brand = "Bianchi",
            model = "Impulso Pro",
            edition = "Terra Camo",
            discipline = BikeDiscipline.GRAVEL_RACE,
            frameHex = 0x5A5D46,
            frameAccentHex = 0x5FD1C5,
            tertiaryHex = 0xB35737,
            barTapeHex = 0x25262B,
            framePattern = FramePattern.TERRA_CAMO,
            wheelStyle = WheelStyle.GRAVEL_TANWALL,
            weightKg = 8.1,
            aeroRating = 3,
            weightRating = 3,
            gravelRating = 4,
        ),
        BikeSpec(
            id = "bianchi_oltre_rc_celeste",
            brand = "Bianchi",
            model = "Oltre RC",
            edition = "Celeste CK16",
            discipline = BikeDiscipline.AERO_ROAD,
            frameHex = 0x5FD1C5,
            frameAccentHex = 0x1E2326,
            tertiaryHex = 0x5FD1C5,
            barTapeHex = 0x1E2326,
            framePattern = FramePattern.TWO_TONE_FADE,
            wheelStyle = WheelStyle.AERO_CARBON_60,
            weightKg = 6.9,
            aeroRating = 5,
            weightRating = 5,
            gravelRating = 1,
        ),
        BikeSpec(
            id = "specialized_sworks_tarmac_sl8",
            brand = "Specialized",
            model = "S-Works Tarmac SL8",
            edition = "Carbon / Crimson",
            discipline = BikeDiscipline.ROAD_RACE,
            frameHex = 0x1F2429,
            frameAccentHex = 0xB71C1C,
            tertiaryHex = 0xD32F2F,
            barTapeHex = 0x1F2429,
            framePattern = FramePattern.TWO_TONE_FADE,
            wheelStyle = WheelStyle.AERO_CARBON_60,
            weightKg = 6.8,
            aeroRating = 4,
            weightRating = 5,
            gravelRating = 1,
        ),
        BikeSpec(
            id = "canyon_grail_cf_slx",
            brand = "Canyon",
            model = "Grail CF SLX",
            edition = "Forest / Sand",
            discipline = BikeDiscipline.GRAVEL,
            frameHex = 0x2F4A3C,
            frameAccentHex = 0xC9B38C,
            tertiaryHex = 0x1E2B24,
            barTapeHex = 0xB28B5C,
            framePattern = FramePattern.RACING_STRIPES,
            wheelStyle = WheelStyle.GRAVEL_TANWALL,
            weightKg = 8.2,
            aeroRating = 3,
            weightRating = 3,
            gravelRating = 4,
        ),
        BikeSpec(
            id = "pinarello_dogma_f",
            brand = "Pinarello",
            model = "Dogma F",
            edition = "Midnight / White",
            discipline = BikeDiscipline.PRO_ROAD,
            frameHex = 0x18294A,
            frameAccentHex = 0xF2F4F7,
            tertiaryHex = 0x3A6EA5,
            barTapeHex = 0x25262B,
            framePattern = FramePattern.RACING_STRIPES,
            wheelStyle = WheelStyle.AERO_CARBON_60,
            weightKg = 6.9,
            aeroRating = 4,
            weightRating = 5,
            gravelRating = 1,
        ),
        BikeSpec(
            id = "cervelo_s5",
            brand = "Cervélo",
            model = "S5",
            edition = "Stealth / Yellow",
            discipline = BikeDiscipline.AERO_SPEED,
            frameHex = 0x1C1E21,
            frameAccentHex = 0xF2C94C,
            tertiaryHex = 0xF2C94C,
            barTapeHex = 0x1C1E21,
            framePattern = FramePattern.CARBON_WEAVE,
            wheelStyle = WheelStyle.AERO_CARBON_60,
            weightKg = 7.2,
            aeroRating = 5,
            weightRating = 4,
            gravelRating = 1,
        ),
        BikeSpec(
            id = "trek_checkpoint_slr",
            brand = "Trek",
            model = "Checkpoint SLR",
            edition = "Lava / Slate",
            discipline = BikeDiscipline.ADVENTURE_GRAVEL,
            frameHex = 0xC83E2B,
            frameAccentHex = 0x2C3238,
            tertiaryHex = 0xE07A5F,
            barTapeHex = 0x2C3238,
            framePattern = FramePattern.TWO_TONE_FADE,
            wheelStyle = WheelStyle.GRAVEL_TANWALL,
            weightKg = 8.4,
            aeroRating = 2,
            weightRating = 2,
            gravelRating = 5,
        ),
        BikeSpec(
            id = "santa_cruz_stigmata",
            brand = "Santa Cruz",
            model = "Stigmata",
            edition = "Sage / Ochre",
            discipline = BikeDiscipline.TRAIL_GRAVEL,
            frameHex = 0x4E5D52,
            frameAccentHex = 0xD49B4B,
            tertiaryHex = 0xD49B4B,
            barTapeHex = 0x25262B,
            framePattern = FramePattern.TERRA_CAMO,
            wheelStyle = WheelStyle.TRAIL_KNOBBY,
            weightKg = 8.7,
            aeroRating = 1,
            weightRating = 2,
            gravelRating = 5,
        ),
    )

    val bikes: List<BikeSpec> get() = BIKES

    /** 6 reale Helme fuer Road, Aero und Trail. */
    val HELMETS: List<HelmetSpec> = listOf(
        HelmetSpec("poc_ventral_air", "POC", "Ventral Air", HelmetStyle.ROAD, 0xF1EEE8),
        HelmetSpec("specialized_evade_3", "Specialized", "S-Works Evade 3", HelmetStyle.AERO, 0x1F2429),
        HelmetSpec("met_trenta_3k", "MET", "Trenta 3K Carbon", HelmetStyle.ROAD, 0x25262B),
        HelmetSpec("giro_aries_spherical", "Giro", "Aries Spherical", HelmetStyle.ROAD, 0x18294A),
        HelmetSpec("fox_speedframe_pro", "Fox", "Speedframe Pro", HelmetStyle.TRAIL_VISOR, 0x5A5D46),
        HelmetSpec("sweet_protection_falconer", "Sweet Protection", "Falconer 2Vi", HelmetStyle.AERO, 0x5FD1C5),
    )

    /** 7 reale Pro-Trikots / Kits. */
    val JERSEYS: List<JerseySpec> = listOf(
        JerseySpec("rapha_pro_team", "Rapha", "Pro Team", JerseyPattern.PRO_STRIPE, 0x18294A, 0xF1EEE8, 0xD8432C, 0x1E2228),
        JerseySpec("maap_evade_pro", "MAAP", "Evade Pro", JerseyPattern.DIAGONAL_BLOCK, 0x3E5A4C, 0xD9C8A9, 0x25262B, 0x25262B),
        JerseySpec("pas_normal_mechanism", "Pas Normal Studios", "Mechanism", JerseyPattern.SOLID, 0x4B5233, 0xF1EEE8, 0x25262B, 0x25262B),
        JerseySpec("castelli_aero_race", "Castelli", "Aero Race 7", JerseyPattern.PRO_STRIPE, 0xC83E2B, 0x1D1E22, 0xF1EEE8, 0x1D1E22),
        JerseySpec("assos_mille_gt", "Assos", "Mille GT", JerseyPattern.PRO_STRIPE, 0x25262B, 0x5FD1C5, 0xF1EEE8, 0x25262B),
        JerseySpec("gravel_terra_camo", "Bianchi Gravel", "Terra Camo", JerseyPattern.TERRA_CAMO, 0x5A5D46, 0x5FD1C5, 0xB35737, 0x3C3E45),
        JerseySpec("night_hi_vis_reflex", "Trailscape", "Hi-Vis Reflex", JerseyPattern.HI_VIS_REFLEX, 0x25262B, 0xD4F030, DEFAULT_HI_VIS_REFLEX_TERTIARY, 0x25262B),
    )

    /** 4 Laufrad- und Reifen-Profile. */
    val WHEELS: List<WheelSpec> = listOf(
        WheelSpec(WheelStyle.ROAD_35, rimDepthMm = 35, tireWidthMm = 28, tanwall = false, weightDeltaKg = 0.0, aeroBonus = 0, gravelBonus = 0),
        WheelSpec(WheelStyle.AERO_CARBON_60, rimDepthMm = 60, tireWidthMm = 28, tanwall = false, weightDeltaKg = 0.08, aeroBonus = 1, gravelBonus = 0),
        WheelSpec(WheelStyle.GRAVEL_TANWALL, rimDepthMm = 38, tireWidthMm = 42, tanwall = true, weightDeltaKg = 0.25, aeroBonus = 0, gravelBonus = 1),
        WheelSpec(WheelStyle.TRAIL_KNOBBY, rimDepthMm = 30, tireWidthMm = 45, tanwall = false, weightDeltaKg = 0.45, aeroBonus = -1, gravelBonus = 2),
    )

    private val ACCESSORY_SPECS: Map<BikeAccessory, AccessorySpecs> = mapOf(
        BikeAccessory.FRAME_BAG to AccessorySpecs(weightDeltaKg = 0.35),
        BikeAccessory.SADDLE_BAG to AccessorySpecs(weightDeltaKg = 0.22),
        BikeAccessory.DUAL_BOTTLES to AccessorySpecs(weightDeltaKg = 0.24),
        BikeAccessory.AERO_BARS to AccessorySpecs(weightDeltaKg = 0.38, aeroBonus = 1),
        BikeAccessory.RADAR_LIGHT to AccessorySpecs(weightDeltaKg = 0.07),
        BikeAccessory.MUDGUARDS to AccessorySpecs(weightDeltaKg = 0.38),
    )

    fun findBike(id: String): BikeSpec? = BIKES.firstOrNull { it.id == id }

    fun findHelmet(id: String): HelmetSpec? = HELMETS.firstOrNull { it.id == id }

    fun findJersey(id: String): JerseySpec? = JERSEYS.firstOrNull { it.id == id }

    fun findWheel(style: WheelStyle): WheelSpec = WHEELS.first { it.style == style }

    fun wheelSpecs(wheelStyle: WheelStyle): WheelSpecs {
        val spec = findWheel(wheelStyle)
        return WheelSpecs(
            weightDeltaKg = spec.weightDeltaKg,
            aeroBonus = spec.aeroBonus,
            gravelBonus = spec.gravelBonus,
        )
    }

    fun accessorySpecs(accessory: BikeAccessory): AccessorySpecs =
        ACCESSORY_SPECS.getValue(accessory)

    fun accessoryWeightGrams(accessory: BikeAccessory): Int =
        (accessorySpecs(accessory).weightDeltaKg * 1000.0).roundToInt()

    /**
     * Berechnet effektives Gesamtgewicht und 1..5-Wertungen fuer Aero, Gewicht und Gravel
     * aus Basisrad, aktuell gewaehltem Laufradsatz und montiertem Zubehoer.
     */
    fun effectiveSpecs(avatar: RiderAvatar): EffectiveBikeSpecs {
        val baseBike = findBike(avatar.bikeModelId) ?: DEFAULT_BIKE_SPEC
        val stockWheel = wheelSpecs(baseBike.wheelStyle)
        val activeWheel = wheelSpecs(avatar.wheelStyle)

        val wheelWeightDelta = activeWheel.weightDeltaKg - stockWheel.weightDeltaKg
        val wheelAeroDelta = activeWheel.aeroBonus - stockWheel.aeroBonus
        val wheelGravelDelta = activeWheel.gravelBonus - stockWheel.gravelBonus

        var accessoryWeightDelta = 0.0
        var accessoryAeroDelta = 0
        var accessoryGravelDelta = 0
        for (acc in avatar.accessories) {
            val specs = accessorySpecs(acc)
            accessoryWeightDelta += specs.weightDeltaKg
            accessoryAeroDelta += specs.aeroBonus
            accessoryGravelDelta += specs.gravelBonus
        }

        val rawWeightKg = (baseBike.weightKg + wheelWeightDelta + accessoryWeightDelta).coerceAtLeast(4.5)
        val totalWeightKg = round(rawWeightKg * 100.0) / 100.0
        val weightDeltaFromStock = totalWeightKg - baseBike.weightKg
        val weightRatingDelta = -(weightDeltaFromStock / WEIGHT_RATING_STEP_KG).roundToInt()

        return EffectiveBikeSpecs(
            weightKg = totalWeightKg,
            aeroRating = (baseBike.aeroRating + wheelAeroDelta + accessoryAeroDelta).coerceIn(1, 5),
            weightRating = (baseBike.weightRating + weightRatingDelta).coerceIn(1, 5),
            gravelRating = (baseBike.gravelRating + wheelGravelDelta + accessoryGravelDelta).coerceIn(1, 5),
        )
    }

    /** Empfiehlt ein passendes Katalograd anhand von Schotteranteil und mittlerer Steigung. */
    fun recommendedBikeFor(gravelRatio: Double, avgGradePct: Double): BikeSpec {
        val id = when {
            gravelRatio >= 0.35 -> BIANCHI_IMPULSO_PRO_ID
            avgGradePct >= 4.0 -> "specialized_sworks_tarmac_sl8"
            else -> "bianchi_oltre_rc_celeste"
        }
        return findBike(id) ?: BIKES.first()
    }

    /** Wendet ein komplettes Radmodell samt Lackierung, Akzenten, Lenkerband und Laufradsatz an. */
    fun applyBike(avatar: RiderAvatar, bike: BikeSpec): RiderAvatar = avatar.copy(
        bikeModelId = bike.id,
        frame = bike.frameHex,
        frameAccent = bike.frameAccentHex,
        barTape = bike.barTapeHex,
        framePattern = bike.framePattern,
        wheelStyle = bike.wheelStyle,
    )

    /** Wendet einen Helm samt Stil und typischer Basisfarbe an. */
    fun applyHelmet(avatar: RiderAvatar, helmet: HelmetSpec): RiderAvatar = avatar.copy(
        helmetModelId = helmet.id,
        helmetStyle = helmet.style,
        helmet = helmet.defaultColorHex,
    )

    /** Wendet ein reales Trikot-Kit samt Muster, Grund-/Akzentfarbe und Hose an. */
    fun applyJersey(avatar: RiderAvatar, kit: JerseySpec): RiderAvatar = avatar.copy(
        jerseyModelId = kit.id,
        pattern = kit.pattern,
        jersey = kit.baseHex,
        jerseyAccent = kit.accentHex,
        bibs = kit.bibsHex,
    )

    fun applyWheelStyle(avatar: RiderAvatar, wheelStyle: WheelStyle): RiderAvatar =
        avatar.copy(wheelStyle = wheelStyle)

    fun toggleAccessory(avatar: RiderAvatar, accessory: BikeAccessory): RiderAvatar =
        avatar.toggleAccessory(accessory)

    /** Dritte Livery-Farbe fuer mehrbandige Rahmenlackierungen (z. B. Terrakotta bei Terra Camo). */
    fun frameTertiaryHex(avatar: RiderAvatar): Int {
        val spec = findBike(avatar.bikeModelId)
        if (spec != null && spec.framePattern == avatar.framePattern) {
            return spec.tertiaryHex
        }
        return when (avatar.framePattern) {
            FramePattern.TERRA_CAMO -> DEFAULT_TERRA_CAMO_TERTIARY
            else -> RiderLook.mixSrgb(avatar.frame, avatar.frameAccent, 0.5)
        }
    }

    /** Dritte Livery-Farbe fuer Trikots (z. B. Terrakotta bei Terra Camo oder Reflex-Silber bei Hi-Vis). */
    fun jerseyTertiaryHex(avatar: RiderAvatar): Int {
        val spec = findJersey(avatar.jerseyModelId)
        if (spec != null && spec.pattern == avatar.pattern) {
            return spec.tertiaryHex
        }
        return when (avatar.pattern) {
            JerseyPattern.TERRA_CAMO -> DEFAULT_TERRA_CAMO_TERTIARY
            JerseyPattern.HI_VIS_REFLEX -> DEFAULT_HI_VIS_REFLEX_TERTIARY
            else -> RiderLook.mixSrgb(avatar.jersey, avatar.jerseyAccent, 0.5)
        }
    }
}

package de.trailscape.core.garage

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
    ) {
        val displayName: String get() = "$brand $model"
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
    )

    const val BIANCHI_IMPULSO_PRO_ID = "bianchi_impulso_pro_terra_camo"
    const val DEFAULT_TERRA_CAMO_TERTIARY = 0xB35737
    const val DEFAULT_HI_VIS_REFLEX_TERTIARY = 0xE8EEF2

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
        ),
    )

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
        WheelSpec(WheelStyle.ROAD_35, rimDepthMm = 35, tireWidthMm = 28, tanwall = false),
        WheelSpec(WheelStyle.AERO_CARBON_60, rimDepthMm = 60, tireWidthMm = 28, tanwall = false),
        WheelSpec(WheelStyle.GRAVEL_TANWALL, rimDepthMm = 38, tireWidthMm = 42, tanwall = true),
        WheelSpec(WheelStyle.TRAIL_KNOBBY, rimDepthMm = 30, tireWidthMm = 45, tanwall = false),
    )

    fun findBike(id: String): BikeSpec? = BIKES.firstOrNull { it.id == id }

    fun findHelmet(id: String): HelmetSpec? = HELMETS.firstOrNull { it.id == id }

    fun findJersey(id: String): JerseySpec? = JERSEYS.firstOrNull { it.id == id }

    fun findWheel(style: WheelStyle): WheelSpec = WHEELS.first { it.style == style }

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

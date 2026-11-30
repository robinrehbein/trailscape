package de.trailscape.core.garage

import de.trailscape.core.KeyValueStore
import de.trailscape.core.SurfaceClass
import de.trailscape.core.indoor.MIN_EFFECTIVE_CRR
import de.trailscape.core.indoor.RideFeel
import de.trailscape.core.indoor.RiderSetup
import de.trailscape.core.indoor.SurfaceKind
import de.trailscape.core.indoor.SurfaceSection
import kotlin.math.max

/**
 * Lokale Einstellung, ob das aktive Rad samt Laufradsatz und Zubehoer aus der
 * Garage real auf die Indoor-Fahrphysik wirkt (`true`) oder alle Raeder
 * gleichgesetzt auf den Profil-Vorgaben fahren (`false`).
 */
object BikePhysicsPrefs {
    const val KEY: String = "trailscape.indoor.realistic_bike_physics"
    const val DEFAULT: Boolean = true

    fun read(store: KeyValueStore): Boolean =
        runCatching { store.getString(KEY) != "false" }.getOrDefault(DEFAULT)

    fun write(store: KeyValueStore, enabled: Boolean) {
        runCatching { store.setString(KEY, enabled.toString()) }
    }
}

/** Grund einer Streckenempfehlung fuer die 1-Tipp-Karte am Indoor-Start. */
enum class BikeRecommendationReason {
    GRAVEL,
    CLIMB,
    AERO,
}

/** Empfohlenes Katalograd samt Begruendung und berechneten Streckenkennwerten. */
data class BikeRecommendation(
    val bike: GarageCatalog.BikeSpec,
    val reason: BikeRecommendationReason,
    val gravelRatio: Double,
    val avgGradePct: Double,
)

/**
 * # Realistische Rad-Physik fuer Indoor-Fahrten
 *
 * Bildet die in der Garage berechneten effektiven Spezifikationen
 * ([GarageCatalog.EffectiveBikeSpecs]: Gewicht in kg, Aero-, Gewichts- und
 * Gravel-Wertung 1..5) zusammen mit dem Streckenbelag ([SurfaceKind]) auf
 * konkrete Parameter fuer [RiderSetup] ab:
 *
 *  * `bikeMassKg`: effektives Radgewicht inkl. Laufradsatz und Anbauteilen.
 *  * `cdaM2`: Luftwiderstandsflaeche aus `aeroRating` (1..5), sodass Aero-Raeder
 *    wie Bianchi Oltre RC oder Cervélo S5 in der Ebene schneller sind.
 *  * `crr`: Rollwiderstand je Belag aus `gravelRating` (1..5): Schmalere
 *    Rennradreifen (`gravelRating = 1`) rollen auf glattem Asphalt schneller,
 *    zahlen abseits von Asphalt aber einen hohen Schotter-Aufschlag;
 *    Gravel-Raeder (`gravelRating = 4..5`, z. B. Bianchi Impulso Pro Terra Camo)
 *    senken diesen Aufschlag deutlich.
 *
 * Ist `realisticBikePhysics = false`, liefert [applyTo] unveraenderte
 * gleichgesetzte Basiswerte (`gravelRating = null`).
 */
object BikePhysicsMapper {

    const val MIN_BIKE_MASS_KG: Double = 4.5
    const val DEFAULT_BIKE_MASS_KG: Double = 7.8

    private val CDA_BY_AERO_RATING = doubleArrayOf(
        0.395, // 1: Trail-Gravel, aufrechte Sitzposition & Stollenreifen
        0.365, // 2: Adventure-Gravel
        0.335, // 3: Gravel-Race / klassisches Rennrad
        0.305, // 4: Leichtes Allround-Rennrad (Tarmac SL8, Dogma F)
        0.296, // 5: Aero-Rennrad mit Hochprofil-Laufraedern (Oltre RC, Cervélo S5)
    )

    private val ASPHALT_CRR_BY_GRAVEL_RATING = doubleArrayOf(
        0.0040, // 1: schmale Rennradreifen auf glattem Asphalt
        0.0045, // 2: All-Road-Reifen
        0.0050, // 3: schneller Gravel-Slick / Semi-Slick
        0.0055, // 4: Gravel-Race-Reifen (42 mm)
        0.0062, // 5: breiter Trail-Stollenreifen (45 mm)
    )

    private val GRAVEL_PENALTY_BY_GRAVEL_RATING = doubleArrayOf(
        2.85, // 1: schmale Slicks sinken auf Schotter/Erde stark ein
        1.75, // 2: All-Road mit spuerbarem Aufschlag
        1.00, // 3: neutraler Referenzwert der SurfaceKind-Tabelle
        0.62, // 4: Gravel-Race daempft Rollverlust deutlich (Impulso Pro, Grail)
        0.42, // 5: Trail-Gravel glaettet groben Schotter und Waldboden am besten
    )

    /** Konkrete Physikwerte eines Rads auf einem Belag. */
    data class PhysicsParameters(
        val bikeMassKg: Double,
        val cdaM2: Double,
        val crr: Double,
    )

    /** Effektive Radmasse in kg (auf [MIN_BIKE_MASS_KG] geklemmt). */
    fun bikeMassKgFor(specs: GarageCatalog.EffectiveBikeSpecs): Double =
        specs.weightKg.takeIf { it.isFinite() && it > 0.0 }?.coerceAtLeast(MIN_BIKE_MASS_KG) ?: DEFAULT_BIKE_MASS_KG

    /** Luftwiderstandsflaeche CdA in m² passend zu `aeroRating` (1..5). */
    fun cdaForAeroRating(aeroRating: Int): Double =
        CDA_BY_AERO_RATING[aeroRating.coerceIn(1, 5) - 1]

    /**
     * Wirksamer Rollwiderstandsbeiwert Crr auf [surface] fuer `gravelRating` (1..5)
     * unter Beruecksichtigung der einstellbaren Belagsstaerke [surfaceStrength].
     */
    fun crrForSurface(
        gravelRating: Int,
        surface: SurfaceKind,
        surfaceStrength: Double = RideFeel.DEFAULT_SURFACE,
    ): Double {
        val g = gravelRating.coerceIn(1, 5)
        val idx = g - 1
        fun raw(kind: SurfaceKind): Double {
            val roughness = max(0.0, kind.crr - SurfaceKind.ASPHALT.crr)
            return ASPHALT_CRR_BY_GRAVEL_RATING[idx] + roughness * GRAVEL_PENALTY_BY_GRAVEL_RATING[idx]
        }
        val s = if (surfaceStrength.isFinite()) {
            surfaceStrength.coerceIn(RideFeel.SURFACE_MIN, RideFeel.SURFACE_MAX)
        } else {
            RideFeel.DEFAULT_SURFACE
        }
        val ref = raw(SurfaceKind.UNKNOWN)
        val target = raw(surface)
        return maxOf(ref + (target - ref) * s, MIN_EFFECTIVE_CRR)
    }

    /** Bildet [specs] und [surface] auf die drei Physikgroessen ab. */
    fun mapSpecs(
        specs: GarageCatalog.EffectiveBikeSpecs,
        surface: SurfaceKind = SurfaceKind.ASPHALT,
        surfaceStrength: Double = RideFeel.DEFAULT_SURFACE,
    ): PhysicsParameters = PhysicsParameters(
        bikeMassKg = bikeMassKgFor(specs),
        cdaM2 = cdaForAeroRating(specs.aeroRating),
        crr = crrForSurface(specs.gravelRating, surface, surfaceStrength),
    )

    /**
     * Uebertraegt [specs] auf [base]. Bei `realisticBikePhysics = false` bleibt
     * das gleichgesetzte Basis-Setup (`gravelRating = null`) erhalten.
     */
    fun applyTo(
        base: RiderSetup,
        specs: GarageCatalog.EffectiveBikeSpecs,
        surface: SurfaceKind = SurfaceKind.ASPHALT,
        realisticBikePhysics: Boolean = true,
    ): RiderSetup {
        if (!realisticBikePhysics) {
            return if (base.gravelRating == null) base else base.copy(gravelRating = null)
        }
        val mapped = mapSpecs(specs, surface, base.surfaceStrength)
        return base.copy(
            bikeMassKg = mapped.bikeMassKg,
            cdaM2 = mapped.cdaM2,
            profileCrr = mapped.crr,
            gravelRating = specs.gravelRating.coerceIn(1, 5),
        )
    }

    /** Uebertraegt die effektiven Spezifikationen des aktiven [avatar] auf [base]. */
    fun applyTo(
        base: RiderSetup,
        avatar: RiderAvatar,
        surface: SurfaceKind = SurfaceKind.ASPHALT,
        realisticBikePhysics: Boolean = true,
    ): RiderSetup {
        if (!realisticBikePhysics) {
            return if (base.gravelRating == null) base else base.copy(gravelRating = null)
        }
        return applyTo(
            base = base,
            specs = GarageCatalog.effectiveSpecs(avatar),
            surface = surface,
            realisticBikePhysics = true,
        )
    }

    /** Empfiehlt anhand von Schotteranteil (`0..1`) und Steigung (%) das passende Katalograd. */
    fun recommendBike(gravelRatio: Double, avgGradePct: Double): BikeRecommendation {
        val safeGravel = if (gravelRatio.isFinite()) gravelRatio.coerceIn(0.0, 1.0) else 0.0
        val safeGrade = if (avgGradePct.isFinite()) avgGradePct.coerceAtLeast(0.0) else 0.0
        val bike = GarageCatalog.recommendedBikeFor(safeGravel, safeGrade)
        val reason = when {
            safeGravel >= 0.35 -> BikeRecommendationReason.GRAVEL
            safeGrade >= 4.0 -> BikeRecommendationReason.CLIMB
            else -> BikeRecommendationReason.AERO
        }
        return BikeRecommendation(
            bike = bike,
            reason = reason,
            gravelRatio = safeGravel,
            avgGradePct = safeGrade,
        )
    }

    /** Anteil unbefestigter Wegabschnitte (`0..1`) einer Strecken-Belagsliste. */
    fun gravelRatioOf(surfaces: List<SurfaceSection>, lengthM: Double): Double {
        if (!lengthM.isFinite() || lengthM <= 0.0 || surfaces.isEmpty()) return 0.0
        val unpavedM = surfaces
            .filter { it.kind.coarse == SurfaceClass.UNPAVED }
            .sumOf { (it.toM - it.fromM).coerceAtLeast(0.0) }
        return (unpavedM / lengthM).coerceIn(0.0, 1.0)
    }

    /** Anteil unbefestigter Wegabschnitte (`0..1`) aus einer Katalog-Belagskarte. */
    fun gravelRatioOf(surfaces: Map<SurfaceKind, Double>): Double {
        if (surfaces.isEmpty()) return 0.0
        val unpaved = surfaces.entries
            .filter { it.key.coarse == SurfaceClass.UNPAVED && it.value.isFinite() && it.value > 0.0 }
            .sumOf { it.value }
        return unpaved.coerceIn(0.0, 1.0)
    }
}

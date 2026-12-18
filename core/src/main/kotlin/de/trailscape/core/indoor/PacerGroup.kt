package de.trailscape.core.indoor

import de.trailscape.core.room.Drafting
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * # Tempomacher-Gruppen (RoboPacers / Pace Partners)
 *
 * Lokale, physikalisch simulierte Tempogruppen nach Vorbild Zwift RoboPacers:
 * Ein Leitfahrer (Pacer) faehrt mit fester W/kg-Stufe entlang der echten
 * Strecke, begleitet von einem kleinen Peloton (3 Mitfahrer), sodass man auch
 * ohne Server Windschatten fahren, Gruppen halten und sich messen kann.
 */
enum class PacerTier(
    val id: String,
    val nameDe: String,
    val nameEn: String,
    val wattsPerKg: Double,
    val riderMassKg: Double,
    val bikeMassKg: Double,
    val badgeColorHex: Long,
    val jerseyIndex: Int,
) {
    EASY(
        id = "pacer_easy",
        nameDe = "Luca · 1,5 W/kg",
        nameEn = "Luca · 1.5 W/kg",
        wattsPerKg = 1.5,
        riderMassKg = 75.0,
        bikeMassKg = 8.0,
        badgeColorHex = 0xFF3B82F6, // Blau (Z1/Z2)
        jerseyIndex = 0,
    ),
    BASE(
        id = "pacer_base",
        nameDe = "Mara · 2,0 W/kg",
        nameEn = "Mara · 2.0 W/kg",
        wattsPerKg = 2.0,
        riderMassKg = 72.0,
        bikeMassKg = 7.8,
        badgeColorHex = 0xFF10B981, // Gruen (Z2)
        jerseyIndex = 2,
    ),
    TEMPO(
        id = "pacer_tempo",
        nameDe = "Jonas · 2,5 W/kg",
        nameEn = "Jonas · 2.5 W/kg",
        wattsPerKg = 2.5,
        riderMassKg = 75.0,
        bikeMassKg = 7.6,
        badgeColorHex = 0xFFF59E0B, // Gelb/Bernstein (Tempo)
        jerseyIndex = 1,
    ),
    FAST(
        id = "pacer_fast",
        nameDe = "Elena · 3,0 W/kg",
        nameEn = "Elena · 3.0 W/kg",
        wattsPerKg = 3.0,
        riderMassKg = 68.0,
        bikeMassKg = 7.4,
        badgeColorHex = 0xFFF97316, // Orange (Sweet Spot)
        jerseyIndex = 3,
    ),
    RACE(
        id = "pacer_race",
        nameDe = "Felix · 3,5 W/kg",
        nameEn = "Felix · 3.5 W/kg",
        wattsPerKg = 3.5,
        riderMassKg = 72.0,
        bikeMassKg = 7.2,
        badgeColorHex = 0xFFEF4444, // Rot (Schwelle)
        jerseyIndex = 4,
    ),
    PRO(
        id = "pacer_pro",
        nameDe = "Clara · 4,0 W/kg",
        nameEn = "Clara · 4.0 W/kg",
        wattsPerKg = 4.0,
        riderMassKg = 66.0,
        bikeMassKg = 7.0,
        badgeColorHex = 0xFFA855F7, // Violett (VO2max)
        jerseyIndex = 5,
    );

    val powerW: Double get() = wattsPerKg * riderMassKg
    fun label(german: Boolean): String = if (german) nameDe else nameEn

    companion object {
        fun byId(id: String?): PacerTier? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Ein sichtbarer Mitfahrer in der Naehe (fuer die Zwift-artige Fahrerliste im HUD
 * und die 3D-Darstellung).
 */
data class NearbyRiderInfo(
    val id: String,
    val name: String,
    val distM: Double,
    val gapM: Double,
    val gapS: Double?,
    val wattsPerKg: Double?,
    val isSelf: Boolean = false,
    val isPacer: Boolean = false,
    val isGhost: Boolean = false,
    val badgeColorHex: Long? = null,
    val hasKomCrown: Boolean = false,
    val hasSprintCrown: Boolean = false,
)

/** Zustand der laufenden Tempomacher-Gruppe fuer Physik (Windschatten) und HUD. */
data class PacerState(
    val tier: PacerTier,
    val pacerDistM: Double,
    val pacerSpeedMps: Double,
    val pacerCadenceRpm: Double,
    val gapM: Double,
    val draftFactor: Double,
    val draftSavingsPct: Int,
    val inDraftZone: Boolean,
    val packRiders: List<PackBotState>,
)

data class PackBotState(
    val id: String,
    val name: String,
    val distM: Double,
    val speedMps: Double,
    val wattsPerKg: Double,
    val jerseyIndex: Int,
)

/**
 * Simuliert den gewaehlten [PacerTier] samt kleinem Peloton entlang der
 * [IndoorRoute] und berechnet den geglaetteten Windschatten-Faktor fuer den
 * eigenen Fahrer.
 */
class PacerSimulation(
    val tier: PacerTier,
    private val route: IndoorRoute,
    private val wind: IndoorWind = IndoorWind.CALM,
    startDistM: Double = 0.0,
) {
    private val setup = RiderSetup(
        riderMassKg = tier.riderMassKg,
        bikeMassKg = tier.bikeMassKg,
        cdaM2 = 0.32,
        profileCrr = 0.0055,
        ftpW = tier.powerW,
    )

    private var pacerDist = startDistM + 6.0 // startet knapp vor dem Fahrer im Sichtfeld
    private var pacerSpeed = 0.0
    private var smoothDraft = 1.0

    // 3 Begleitfahrer im Peloton mit kleinem Abstand um den Tempomacher
    private val packOffsets = doubleArrayOf(-2.5, 3.0, -5.5)
    private val packNames = arrayOf("Sven", "Kira", "Tom")
    private val packWkgDelta = doubleArrayOf(-0.1, 0.1, -0.15)

    fun reset(atDistM: Double) {
        pacerDist = atDistM + 6.0
        pacerSpeed = 0.0
        smoothDraft = 1.0
    }

    /**
     * Schreibt den Tempomacher um [dtS] Sekunden fort und liefert den
     * aktualisierten [PacerState] inklusive Windschatten fuer [riderDistM].
     */
    fun step(dtS: Double, riderDistM: Double, riderSpeedMps: Double): PacerState {
        val stepS = dtS.coerceIn(0.0, 2.0)
        if (stepS > 0.0) {
            val sample = route.sampleAt(pacerDist)
            // Realistische Steigungs-Taktik: bergauf leicht +10% W, bergab leicht -10% W (wie Zwift RoboPacers)
            val gradeFactor = when {
                sample.gradePct >= 4.0 -> 1.10
                sample.gradePct <= -3.0 -> 0.85
                else -> 1.0
            }
            val effectivePower = tier.powerW * gradeFactor
            val phys = advancePhysics(
                speedMps = pacerSpeed,
                powerW = effectivePower,
                gradePct = sample.gradePct,
                crr = effectiveCrr(sample.surface.kind, setup.profileCrr),
                eleM = sample.eleM,
                headwindMps = headwindMps(wind, sample.headingDeg),
                rider = setup,
                dtS = stepS,
            )
            pacerSpeed = phys.speedMps
            pacerDist += phys.distanceM
            if (!route.isLoop && pacerDist > route.lengthM) {
                pacerDist = route.lengthM
                pacerSpeed = 0.0
            }
        }

        // Pack-Positionen rund um den Tempomacher
        val pack = packOffsets.indices.map { i ->
            val d = (pacerDist + packOffsets[i]).coerceAtLeast(0.0)
            PackBotState(
                id = "${tier.id}_pack_$i",
                name = packNames[i],
                distM = d,
                speedMps = pacerSpeed,
                wattsPerKg = (tier.wattsPerKg + packWkgDelta[i]).coerceAtLeast(1.0),
                jerseyIndex = (tier.jerseyIndex + i + 1) % 6,
            )
        }

        // Naechsten Vordermann fuer Windschatten bestimmen (Pacer + Pack)
        var bestAhead = Double.MAX_VALUE
        val candidates = listOf(pacerDist) + pack.map { it.distM }
        for (cDist in candidates) {
            val delta = cDist - riderDistM
            if (delta >= Drafting.BIKE_LENGTH_M / 2.0 && delta < bestAhead) {
                bestAhead = delta
            }
        }
        val targetDraft = if (bestAhead < Double.MAX_VALUE && riderSpeedMps >= 3.0) {
            val wheelGap = (bestAhead - Drafting.BIKE_LENGTH_M).coerceAtLeast(0.0)
            (1.0 - Drafting.reductionForGap(wheelGap)).coerceIn(Drafting.MIN_FACTOR, 1.0)
        } else {
            1.0
        }
        smoothDraft = if (stepS > 0.0) {
            Drafting.smoothFactor(smoothDraft, targetDraft, stepS, tauS = 0.9)
        } else {
            smoothDraft
        }
        val savingsPct = ((1.0 - smoothDraft) * 100.0).roundToInt().coerceIn(0, 25)
        val cadence = if (pacerSpeed > 0.5) {
            (84.0 + (tier.wattsPerKg - 2.0) * 3.0).coerceIn(72.0, 96.0)
        } else {
            0.0
        }

        return PacerState(
            tier = tier,
            pacerDistM = pacerDist,
            pacerSpeedMps = pacerSpeed,
            pacerCadenceRpm = cadence,
            gapM = pacerDist - riderDistM,
            draftFactor = smoothDraft,
            draftSavingsPct = savingsPct,
            inDraftZone = savingsPct >= 5,
            packRiders = pack,
        )
    }

    /** Baut eine nach Distanz sortierte Liste naher Fahrer fuer das HUD. */
    fun nearbyList(
        state: PacerState,
        riderDistM: Double,
        riderSpeedMps: Double,
        riderPowerW: Int?,
        riderMassKg: Double,
        selfLabel: String,
        german: Boolean,
        ghostDistM: Double? = null,
        ghostLabel: String? = null,
        ghostPowerW: Double? = null,
    ): List<NearbyRiderInfo> {
        val list = mutableListOf<NearbyRiderInfo>()
        val safeSpeed = maxOf(riderSpeedMps, state.pacerSpeedMps, 2.0)

        fun gapTime(deltaM: Double): Double? =
            if (safeSpeed > 0.5) deltaM / safeSpeed else null

        // Selbst
        list += NearbyRiderInfo(
            id = "self",
            name = selfLabel,
            distM = riderDistM,
            gapM = 0.0,
            gapS = 0.0,
            wattsPerKg = if (riderPowerW != null && riderMassKg > 20.0) riderPowerW / riderMassKg else null,
            isSelf = true,
        )
        // Pacer
        list += NearbyRiderInfo(
            id = state.tier.id,
            name = state.tier.label(german),
            distM = state.pacerDistM,
            gapM = state.gapM,
            gapS = gapTime(state.gapM),
            wattsPerKg = state.tier.wattsPerKg,
            isPacer = true,
            badgeColorHex = state.tier.badgeColorHex,
        )
        // Pack
        for (bot in state.packRiders) {
            val g = bot.distM - riderDistM
            if (abs(g) <= 250.0) {
                list += NearbyRiderInfo(
                    id = bot.id,
                    name = bot.name,
                    distM = bot.distM,
                    gapM = g,
                    gapS = gapTime(g),
                    wattsPerKg = bot.wattsPerKg,
                )
            }
        }
        // Optionaler Geist
        if (ghostDistM != null && ghostDistM.isFinite() && ghostLabel != null) {
            val safeRiderDist = if (riderDistM.isFinite()) riderDistM else 0.0
            val g = ghostDistM - safeRiderDist
            list += NearbyRiderInfo(
                id = "ghost",
                name = ghostLabel,
                distM = ghostDistM,
                gapM = g,
                gapS = gapTime(g),
                wattsPerKg = if (ghostPowerW != null && riderMassKg > 20.0) ghostPowerW / riderMassKg else null,
                isGhost = true,
            )
        }
        return list.filter { it.distM.isFinite() }.sortedByDescending { it.distM }
    }
}

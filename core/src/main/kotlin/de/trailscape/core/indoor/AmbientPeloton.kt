package de.trailscape.core.indoor

import de.trailscape.core.indoor.world.PacerWorldActor
import de.trailscape.core.room.Drafting
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ein frisch ueberholter Mitfahrer in der freien Fahrt. */
data class AmbientOvertake(
    val riderId: String,
    val riderName: String,
    val rewardXp: Long = OVERTAKE_REWARD_XP,
    val rewardDrops: Long = OVERTAKE_REWARD_DROPS,
) {
    companion object {
        const val OVERTAKE_REWARD_XP: Long = 10L
        const val OVERTAKE_REWARD_DROPS: Long = 15L
    }
}

/** Naechster vorausfahrender Mitfahrer als greifbares Aufholziel (`8..110 m`). */
data class AmbientChaseTarget(
    val riderId: String,
    val name: String,
    val gapM: Double,
    val wattsPerKg: Double,
)

/** Zustand eines simulierten Mitfahrers im freien Peloton. */
data class AmbientBotState(
    val id: String,
    val name: String,
    val distM: Double,
    val speedMps: Double,
    val cadenceRpm: Double,
    val wattsPerKg: Double,
    val jerseyIndex: Int,
    val lateralOffsetM: Double,
    val badgeColorHex: Long,
)

/** Gesamtzustand des freien Ambient-Pelotons nach einem Zeitschritt. */
data class AmbientPelotonState(
    val bots: List<AmbientBotState>,
    val draftFactor: Double,
    val draftSavingsPct: Int,
    val inDraftZone: Boolean,
    val justOvertaken: AmbientOvertake?,
    val chaseTarget: AmbientChaseTarget?,
)

/**
 * # Lebendige Strasse im freien Fahren (`AmbientPelotonSimulation`)
 *
 * Simuliert 5 benannte Mitfahrer (`Lukas`, `Maren`, `Tobi`, `Nora`, `Jan`) mit
 * weich an das eigene FTP/kg-Niveau kalibrierter Leistung entlang der echten
 * [IndoorRoute] ueber [advancePhysics]:
 *  * bergauf langsamer, bergab schneller;
 *  * automatischer Respawn hinter dem Dunst, wenn sie zu weit vor/zurueckfallen,
 *    sodass immer erreichbare Mitfahrer im Blickfeld bleiben;
 *  * echtes Free-Ride-Drafting hinter dem Vordermann;
 *  * einmaliger Ueberhol-Bonus (`+10 XP · +15 Drops`) je Bot-Spawning.
 */
class AmbientPelotonSimulation(
    private val route: IndoorRoute,
    private val wind: IndoorWind = IndoorWind.CALM,
    startDistM: Double = 0.0,
    riderFtpW: Double = 220.0,
    riderMassKg: Double = 75.0,
    seed: Long = 42L,
) {
    private data class BotSpec(
        val id: String,
        val name: String,
        val ftpScale: Double,
        val massKg: Double,
        val jerseyIndex: Int,
        val baseLateralM: Double,
        val badgeColorHex: Long,
        val initialGapM: Double,
    )

    private class BotRuntime(
        val spec: BotSpec,
        val setup: RiderSetup,
        val wattsPerKg: Double,
        val powerW: Double,
        var distM: Double,
        var speedMps: Double,
        var overtakeAwardedThisSpawn: Boolean = false,
        var prevGapToPlayerM: Double? = null,
    )

    private val rnd = java.util.Random(seed)
    private val safeMass = if (riderMassKg.isFinite()) riderMassKg.coerceIn(45.0, 130.0) else 75.0
    private val safeFtp = if (riderFtpW.isFinite()) riderFtpW.coerceIn(90.0, 500.0) else 220.0
    private val playerWkg = (safeFtp / safeMass).coerceIn(1.4, 4.5)

    private val specs = listOf(
        BotSpec("amb_lukas", "Lukas", 0.78, 76.0, 0, -0.75, 0xFF3B82F6, 18.0),
        BotSpec("amb_maren", "Maren", 0.90, 65.0, 1, 0.35, 0xFF10B981, 46.0),
        BotSpec("amb_tobi", "Tobi", 1.00, 74.0, 2, -0.30, 0xFFF59E0B, 78.0),
        BotSpec("amb_nora", "Nora", 1.12, 62.0, 3, 0.80, 0xFFEC4899, 125.0),
        BotSpec("amb_jan", "Jan", 1.25, 78.0, 4, 0.05, 0xFFA855F7, -28.0),
    )

    private val bots: List<BotRuntime> = specs.map { spec ->
        val wkg = (playerWkg * spec.ftpScale).coerceIn(1.4, 4.4)
        val pW = wkg * spec.massKg
        val d = clampRouteDist(startDistM + spec.initialGapM)
        val initSample = route.sampleAt(d)
        val initSpeed = steadySpeedForPower(pW, initSample.gradePct, spec.massKg)
        BotRuntime(
            spec = spec,
            setup = RiderSetup(
                riderMassKg = spec.massKg,
                bikeMassKg = 7.8,
                cdaM2 = 0.32,
                profileCrr = 0.0055,
                ftpW = pW,
            ),
            wattsPerKg = wkg,
            powerW = pW,
            distM = d,
            speedMps = initSpeed,
            prevGapToPlayerM = signedGapM(d, startDistM),
        )
    }

    private var smoothDraft: Double = 1.0
    private var latestBots: List<AmbientBotState> = buildBotStates()

    fun reset(atDistM: Double) {
        bots.forEach { b ->
            val d = clampRouteDist(atDistM + b.spec.initialGapM)
            b.distM = d
            val s = route.sampleAt(d)
            b.speedMps = steadySpeedForPower(b.powerW, s.gradePct, b.spec.massKg)
            b.overtakeAwardedThisSpawn = false
            b.prevGapToPlayerM = signedGapM(d, atDistM)
        }
        smoothDraft = 1.0
        latestBots = buildBotStates()
    }

    fun step(dtS: Double, riderDistM: Double, riderSpeedMps: Double): AmbientPelotonState {
        val stepS = dtS.coerceIn(0.0, 2.0)
        var overtaken: AmbientOvertake? = null

        for (b in bots) {
            if (stepS > 0.0) {
                val sample = route.sampleAt(b.distM)
                val gradeBoost = when {
                    sample.gradePct >= 4.0 -> 1.08
                    sample.gradePct <= -3.0 -> 0.85
                    else -> 1.0
                }
                val phys = advancePhysics(
                    speedMps = b.speedMps,
                    powerW = b.powerW * gradeBoost,
                    gradePct = sample.gradePct,
                    crr = effectiveCrr(sample.surface.kind, b.setup.profileCrr),
                    eleM = sample.eleM,
                    headwindMps = headwindMps(wind, sample.headingDeg),
                    rider = b.setup,
                    dtS = stepS,
                )
                b.speedMps = phys.speedMps
                b.distM += phys.distanceM
                if (!route.isLoop && route.lengthM > 0.0) {
                    if (b.distM >= route.lengthM) {
                        // Auf einer Streckenfahrt kurz vor dem Fahrer neu positionieren, solange Platz bis Ziel ist
                        respawnRelative(b, riderDistM, forceBehind = riderDistM > route.lengthM - 150.0)
                    } else if (b.distM < 0.0) {
                        b.distM = 0.0
                    }
                }
            }

            val gap = signedGapM(b.distM, riderDistM)
            val prevGap = b.prevGapToPlayerM

            // Ueberhol-Erkennung: Spieler lag mindestens 1,5 m hinter Bot und liegt nun >= 1,5 m davor
            val passedNow = !b.overtakeAwardedThisSpawn &&
                riderSpeedMps >= 2.0 &&
                prevGap != null &&
                prevGap >= 1.5 &&
                gap <= -1.5 &&
                abs(prevGap - gap) < 40.0
            var deferGapUpdate = false
            if (passedNow) {
                if (overtaken == null) {
                    b.overtakeAwardedThisSpawn = true
                    overtaken = AmbientOvertake(
                        riderId = b.spec.id,
                        riderName = b.spec.name,
                    )
                } else {
                    // Zweiter Bot im selben Tick ueberholt: erst im naechsten Tick ausloesen
                    deferGapUpdate = true
                }
            }

            // Ausserhalb des Sichtfensters -> sauber ausser Sichtweite neu spawnen
            if (gap < -BEHIND_DESPAWN_M || gap > AHEAD_DESPAWN_M) {
                val spawnBehind = b.spec.ftpScale > 1.10 && rnd.nextDouble() < 0.35
                respawnRelative(b, riderDistM, forceBehind = spawnBehind)
            } else if (!deferGapUpdate) {
                b.prevGapToPlayerM = gap
            }
        }

        // Windschatten zum naechsten Vordermann
        var bestAhead = Double.MAX_VALUE
        for (b in bots) {
            val delta = signedGapM(b.distM, riderDistM)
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

        // Greifbares Aufholziel 8..110 m vor dem Spieler
        var chase: AmbientChaseTarget? = null
        var bestChaseGap = Double.MAX_VALUE
        for (b in bots) {
            val delta = signedGapM(b.distM, riderDistM)
            if (delta in 8.0..110.0 && delta < bestChaseGap) {
                bestChaseGap = delta
                chase = AmbientChaseTarget(
                    riderId = b.spec.id,
                    name = b.spec.name,
                    gapM = delta,
                    wattsPerKg = b.wattsPerKg,
                )
            }
        }

        latestBots = buildBotStates()
        return AmbientPelotonState(
            bots = latestBots,
            draftFactor = smoothDraft,
            draftSavingsPct = savingsPct,
            inDraftZone = savingsPct >= 5,
            justOvertaken = overtaken,
            chaseTarget = chase,
        )
    }

    fun worldActors(): List<PacerWorldActor> = latestBots.map { b ->
        PacerWorldActor(
            distM = b.distM,
            speedMps = b.speedMps,
            cadenceRpm = b.cadenceRpm,
            lateralOffsetM = b.lateralOffsetM,
            badgeColorHex = b.badgeColorHex,
        )
    }

    fun nearbyList(
        riderDistM: Double,
        riderSpeedMps: Double,
        riderPowerW: Int?,
        riderMassKg: Double,
        selfLabel: String,
        ghostDistM: Double? = null,
        ghostLabel: String? = null,
        ghostPowerW: Double? = null,
    ): List<NearbyRiderInfo> {
        val list = mutableListOf<NearbyRiderInfo>()
        val safeSpeed = maxOf(riderSpeedMps, latestBots.maxOfOrNull { it.speedMps } ?: 2.0, 2.0)

        fun gapTime(deltaM: Double): Double? = if (safeSpeed > 0.5) deltaM / safeSpeed else null

        list += NearbyRiderInfo(
            id = "self",
            name = selfLabel,
            distM = riderDistM,
            gapM = 0.0,
            gapS = 0.0,
            wattsPerKg = if (riderPowerW != null && riderMassKg > 20.0) riderPowerW / riderMassKg else null,
            isSelf = true,
        )
        for (b in latestBots) {
            val g = signedGapM(b.distM, riderDistM)
            if (abs(g) <= 260.0) {
                list += NearbyRiderInfo(
                    id = b.id,
                    name = b.name,
                    distM = b.distM,
                    gapM = g,
                    gapS = gapTime(g),
                    wattsPerKg = b.wattsPerKg,
                    badgeColorHex = b.badgeColorHex,
                )
            }
        }
        if (ghostDistM != null && ghostLabel != null) {
            val g = signedGapM(ghostDistM, riderDistM)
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
        return list.sortedByDescending {
            if (it.isSelf) riderDistM else riderDistM + it.gapM
        }
    }

    /** Liefert den naechsten Bot in Reichweite (±90 m), der ein Ride-On erwidern kann. */
    fun pickRideOnResponder(riderDistM: Double): String? {
        var bestName: String? = null
        var bestAbs = 90.01
        for (b in latestBots) {
            val d = abs(signedGapM(b.distM, riderDistM))
            if (d < bestAbs) {
                bestAbs = d
                bestName = b.name
            }
        }
        return bestName
    }

    private fun buildBotStates(): List<AmbientBotState> = bots.map { b ->
        val cad = if (b.speedMps > 0.5) (76.0 + (b.wattsPerKg - 2.0) * 4.0).coerceIn(72.0, 96.0) else 0.0
        AmbientBotState(
            id = b.spec.id,
            name = b.spec.name,
            distM = b.distM,
            speedMps = b.speedMps,
            cadenceRpm = cad,
            wattsPerKg = b.wattsPerKg,
            jerseyIndex = b.spec.jerseyIndex,
            lateralOffsetM = b.spec.baseLateralM,
            badgeColorHex = b.spec.badgeColorHex,
        )
    }

    private fun respawnRelative(b: BotRuntime, riderDistM: Double, forceBehind: Boolean) {
        val offset = if (forceBehind) {
            -(40.0 + rnd.nextDouble() * 30.0)
        } else {
            110.0 + rnd.nextDouble() * 110.0
        }
        val candidate = riderDistM + offset
        b.distM = if (!route.isLoop && route.lengthM > 0.0) {
            candidate.coerceIn(0.0, (route.lengthM - 5.0).coerceAtLeast(0.0))
        } else {
            candidate
        }
        val sample = route.sampleAt(b.distM)
        b.speedMps = steadySpeedForPower(b.powerW, sample.gradePct, b.spec.massKg)
        b.overtakeAwardedThisSpawn = false
        b.prevGapToPlayerM = signedGapM(b.distM, riderDistM)
    }

    private fun clampRouteDist(distM: Double): Double =
        if (!route.isLoop && route.lengthM > 0.0) distM.coerceIn(0.0, route.lengthM) else distM

    private fun signedGapM(targetDistM: Double, originDistM: Double): Double {
        val raw = targetDistM - originDistM
        val len = route.lengthM
        if (!route.isLoop || len <= 1.0) return raw
        var mod = raw % len
        if (mod > len / 2.0) mod -= len
        if (mod < -len / 2.0) mod += len
        return mod
    }

    private fun steadySpeedForPower(powerW: Double, gradePct: Double, massKg: Double): Double {
        val slopeSpeed = (8.2 - gradePct.coerceIn(-10.0, 18.0) * 0.42 + (powerW - 180.0) * 0.014)
        return slopeSpeed.coerceIn(2.8, 13.5 + (massKg * 0.0))
    }

    companion object {
        const val BEHIND_DESPAWN_M: Double = 90.0
        const val AHEAD_DESPAWN_M: Double = 240.0
    }
}

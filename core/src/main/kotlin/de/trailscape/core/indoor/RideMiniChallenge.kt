package de.trailscape.core.indoor

import kotlin.math.roundToLong

enum class MiniChallengeKind(
    val holdDurationS: Double,
    val baseXp: Long,
    val baseDrops: Long,
    val accentHex: Long,
) {
    SPRINT_SPARK(15.0, 45L, 80L, 0xFFF97316),
    CADENCE_FLOW(25.0, 35L, 60L, 0xFF0EA5E9),
    DRAFT_HUNTER(20.0, 40L, 70L, 0xFF38BDF8),
    CLIMB_RHYTHM(30.0, 50L, 85L, 0xFF10B981),
}

data class ActiveMiniChallenge(
    val kind: MiniChallengeKind,
    val titleDe: String,
    val titleEn: String,
    val holdProgress: Float,
    val holdRemainingS: Int,
    val windowRemainingS: Int,
    val rewardXp: Long,
    val rewardDrops: Long,
    val comboCount: Int,
    val inZoneNow: Boolean,
) {
    fun title(german: Boolean): String = if (german) titleDe else titleEn
}

data class MiniChallengeOutcome(
    val kind: MiniChallengeKind,
    val bonusXp: Long,
    val bonusDrops: Long,
    val comboCount: Int,
)

data class MiniChallengeStepResult(
    val active: ActiveMiniChallenge? = null,
    val completed: MiniChallengeOutcome? = null,
)

/**
 * # Spontane Free-Ride Blitz-Challenges (`RideMiniChallengeEngine`)
 *
 * Bietet waehrend freier SIM-Fahrten (nie im ERG-Modus und nie mitten in einem
 * aktiven Anstieg/Sprint-Segment) kleine 15..30-Sekunden-Ziele an:
 *  * **Sprint-Funke:** 15 s >= 115 % FTP
 *  * **Trittfrequenz-Flow:** 25 s in 82..98 U/min
 *  * **Windschatten-Jaeger:** 20 s aktiv im Windschatten (>= 5 %)
 *  * **Berg-Rhythmus:** 30 s >= 90 % FTP am Berg (>= 3 %)
 *
 * Kein Zwang und keine Strafe beim Ablauf — wer mitmacht, baut eine Kombo
 * (+15 % Drops je Kombo bis 3x) auf.
 */
class RideMiniChallengeEngine(
    private val firstSpawnMovingS: Double = FIRST_SPAWN_MOVING_S,
    private val cooldownMovingS: Double = COOLDOWN_MOVING_S,
    private val offerWindowS: Double = OFFER_WINDOW_S,
) {
    private var movingS: Double = 0.0
    private var nextSpawnAtMovingS: Double = firstSpawnMovingS
    private var currentKind: MiniChallengeKind? = null
    private var holdAccumS: Double = 0.0
    private var elapsedSinceSpawnS: Double = 0.0
    private var comboCount: Int = 0
    private var rotateIdx: Int = 0

    fun reset() {
        movingS = 0.0
        nextSpawnAtMovingS = firstSpawnMovingS
        currentKind = null
        holdAccumS = 0.0
        elapsedSinceSpawnS = 0.0
        comboCount = 0
        rotateIdx = 0
    }

    fun step(
        dtS: Double,
        running: Boolean,
        isSimMode: Boolean,
        inActiveSegment: Boolean,
        powerW: Int?,
        ftpW: Double,
        cadenceRpm: Int?,
        gradePct: Double,
        draftSavingsPct: Int,
        hasOtherRiders: Boolean,
    ): MiniChallengeStepResult {
        val safeFtp = if (ftpW.isFinite()) ftpW.coerceIn(90.0, 500.0) else 220.0
        if (!isSimMode) {
            if (currentKind != null) {
                currentKind = null
                holdAccumS = 0.0
                elapsedSinceSpawnS = 0.0
            }
            return MiniChallengeStepResult()
        }
        if (!running) {
            return MiniChallengeStepResult(active = buildUi(inZone = false, ftpW = safeFtp), completed = null)
        }
        val step = dtS.coerceIn(0.0, 2.0)
        if (step > 0.0) {
            movingS += step
        }

        // Waehrend eines aktiven KOM/Sprint-Segments pausiert bzw. spawnt keine Blitz-Challenge
        if (inActiveSegment) {
            if (currentKind != null) {
                currentKind = null
                holdAccumS = 0.0
                nextSpawnAtMovingS = movingS + 45.0
            }
            return MiniChallengeStepResult()
        }

        var kind = currentKind
        if (kind == null) {
            if (movingS >= nextSpawnAtMovingS) {
                kind = pickNextKind(gradePct = gradePct, hasOtherRiders = hasOtherRiders)
                currentKind = kind
                holdAccumS = 0.0
                elapsedSinceSpawnS = 0.0
            } else {
                return MiniChallengeStepResult()
            }
        } else if (step > 0.0) {
            elapsedSinceSpawnS += step
        }

        val inZone = isConditionMet(
            kind = kind,
            powerW = powerW ?: 0,
            ftpW = safeFtp,
            cadenceRpm = cadenceRpm ?: 0,
            draftSavingsPct = draftSavingsPct,
        )

        if (inZone && step > 0.0) {
            holdAccumS += step
        } else if (step > 0.0) {
            // Kleiner Abfall bei kurzem Durchschnaufen, aber nicht sofort hart auf 0
            holdAccumS = (holdAccumS - step * 0.4).coerceAtLeast(0.0)
        }

        if (holdAccumS >= kind.holdDurationS) {
            comboCount = (comboCount + 1).coerceAtMost(MAX_COMBO)
            val comboFactor = 1.0 + (comboCount - 1) * 0.15
            val outcome = MiniChallengeOutcome(
                kind = kind,
                bonusXp = kind.baseXp,
                bonusDrops = (kind.baseDrops * comboFactor).roundToLong(),
                comboCount = comboCount,
            )
            currentKind = null
            holdAccumS = 0.0
            nextSpawnAtMovingS = movingS + cooldownMovingS
            return MiniChallengeStepResult(active = null, completed = outcome)
        }

        // Sanftes Ablaufen ohne Strafe, wenn Spieler sich anders entscheidet
        val maxWindow = offerWindowS + kind.holdDurationS
        if (elapsedSinceSpawnS >= maxWindow && !inZone) {
            currentKind = null
            holdAccumS = 0.0
            comboCount = 0
            nextSpawnAtMovingS = movingS + cooldownMovingS
            return MiniChallengeStepResult()
        }

        return MiniChallengeStepResult(
            active = buildUi(inZone = inZone, ftpW = safeFtp),
            completed = null,
        )
    }

    private fun pickNextKind(gradePct: Double, hasOtherRiders: Boolean): MiniChallengeKind {
        if (gradePct >= 3.0) {
            rotateIdx++
            return MiniChallengeKind.CLIMB_RHYTHM
        }
        val pool = buildList {
            add(MiniChallengeKind.SPRINT_SPARK)
            add(MiniChallengeKind.CADENCE_FLOW)
            if (hasOtherRiders) add(MiniChallengeKind.DRAFT_HUNTER)
        }
        val picked = pool[rotateIdx % pool.size]
        rotateIdx++
        return picked
    }

    private fun isConditionMet(
        kind: MiniChallengeKind,
        powerW: Int,
        ftpW: Double,
        cadenceRpm: Int,
        draftSavingsPct: Int,
    ): Boolean = when (kind) {
        MiniChallengeKind.SPRINT_SPARK -> powerW >= (ftpW * 1.15).roundToLong()
        MiniChallengeKind.CADENCE_FLOW -> cadenceRpm in 82..98
        MiniChallengeKind.DRAFT_HUNTER -> draftSavingsPct >= 5
        MiniChallengeKind.CLIMB_RHYTHM -> powerW >= (ftpW * 0.90).roundToLong()
    }

    private fun buildUi(inZone: Boolean, ftpW: Double): ActiveMiniChallenge? {
        val kind = currentKind ?: return null
        val nextCombo = (comboCount + 1).coerceAtMost(MAX_COMBO)
        val comboFactor = 1.0 + (nextCombo - 1) * 0.15
        val remS = (kind.holdDurationS - holdAccumS).coerceAtLeast(0.0).roundToLong().toInt()
        val windowRem = ((offerWindowS + kind.holdDurationS) - elapsedSinceSpawnS).coerceAtLeast(0.0).roundToLong().toInt()
        val targetSprintW = (ftpW * 1.15).roundToLong()
        val targetClimbW = (ftpW * 0.90).roundToLong()
        val (de, en) = when (kind) {
            MiniChallengeKind.SPRINT_SPARK -> "Sprint-Funke: ≥$targetSprintW W (${remS}s)" to "Sprint Spark: ≥${targetSprintW}W (${remS}s)"
            MiniChallengeKind.CADENCE_FLOW -> "Trittfrequenz-Flow: 82–98 rpm (${remS}s)" to "Cadence Flow: 82–98 rpm (${remS}s)"
            MiniChallengeKind.DRAFT_HUNTER -> "Windschatten halten (${remS}s)" to "Hold the Draft (${remS}s)"
            MiniChallengeKind.CLIMB_RHYTHM -> "Berg-Rhythmus: ≥$targetClimbW W (${remS}s)" to "Climb Rhythm: ≥${targetClimbW}W (${remS}s)"
        }
        return ActiveMiniChallenge(
            kind = kind,
            titleDe = de,
            titleEn = en,
            holdProgress = (holdAccumS / kind.holdDurationS).toFloat().coerceIn(0f, 1f),
            holdRemainingS = remS,
            windowRemainingS = windowRem,
            rewardXp = kind.baseXp,
            rewardDrops = (kind.baseDrops * comboFactor).roundToLong(),
            comboCount = comboCount,
            inZoneNow = inZone,
        )
    }

    companion object {
        const val FIRST_SPAWN_MOVING_S: Double = 90.0
        const val COOLDOWN_MOVING_S: Double = 240.0
        const val OFFER_WINDOW_S: Double = 60.0
        const val MAX_COMBO: Int = 3
    }
}

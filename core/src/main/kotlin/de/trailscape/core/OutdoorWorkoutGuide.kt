package de.trailscape.core

import de.trailscape.core.indoor.ErgStep
import de.trailscape.core.indoor.ErgStepKind
import de.trailscape.core.indoor.ErgWorkout
import kotlin.math.roundToInt

/** Ist-Leistung draussen relativ zur Zielzone (±5 %, mind. ±10 W). */
enum class WorkoutPowerZoneStatus {
    BELOW,
    IN_ZONE,
    ABOVE,
    NO_POWER,
}

/** Anzeigezustand der gefuehrten Outdoor-Intervalleinheit im Cockpit. */
data class OutdoorWorkoutSnapshot(
    val workoutTitle: String,
    val stepIndex: Int,
    val stepCount: Int,
    val stepKind: ErgStepKind,
    val targetW: Int,
    val targetMinW: Int,
    val targetMaxW: Int,
    val remainingStepS: Int,
    val totalRemainingS: Int,
    val progressFraction: Float,
    val nextTargetW: Int?,
    val zoneStatus: WorkoutPowerZoneStatus,
    val done: Boolean,
)

/** Einmalige Sprach-/Cockpit-Hinweise waehrend eines strukturierten Outdoor-Workouts. */
sealed interface OutdoorWorkoutCue {
    data class StepStarted(val stepIndex: Int, val kind: ErgStepKind, val targetW: Int, val durationS: Int) : OutdoorWorkoutCue
    data class Countdown10s(val nextTargetW: Int) : OutdoorWorkoutCue
    data object Finished : OutdoorWorkoutCue
}

/**
 * Fuehrt durch ein strukturiertes [ErgWorkout] waehrend einer Outdoor-Fahrt —
 * basierend auf aktiver Fahrzeit (`elapsedS`), mit Zonenpruefung, Skip-Funktion
 * und Hinweisen fuer TTS ([OutdoorVoiceNavigator]). Rein in `:core`.
 */
class OutdoorWorkoutController(
    val workout: ErgWorkout,
    ftpW: Double,
) {
    private val effectiveFtp = ftpW.coerceIn(60.0, 600.0)
    private var skippedSecondsOffset = 0
    private var lastAnnouncedStep = -1
    private var lastCountdownStep = -1
    private var announcedFinished = false

    val totalDurationS: Int = workout.steps.sumOf { it.durationS.coerceAtLeast(1) }.coerceAtLeast(1)

    fun tick(activeElapsedS: Int, currentPowerW: Int?): Pair<OutdoorWorkoutSnapshot, OutdoorWorkoutCue?> {
        val steps = workout.steps
        if (steps.isEmpty()) {
            val doneSnap = OutdoorWorkoutSnapshot(
                workoutTitle = workout.title,
                stepIndex = 0,
                stepCount = 0,
                stepKind = ErgStepKind.STEADY,
                targetW = 0,
                targetMinW = 0,
                targetMaxW = 0,
                remainingStepS = 0,
                totalRemainingS = 0,
                progressFraction = 1f,
                nextTargetW = null,
                zoneStatus = WorkoutPowerZoneStatus.NO_POWER,
                done = true,
            )
            val cue = if (!announcedFinished) {
                announcedFinished = true
                OutdoorWorkoutCue.Finished
            } else {
                null
            }
            return doneSnap to cue
        }

        val effectiveElapsed = (activeElapsedS + skippedSecondsOffset).coerceAtLeast(0)
        var acc = 0
        var activeIdx = -1
        var stepEnd = 0
        for (i in steps.indices) {
            val dur = steps[i].durationS.coerceAtLeast(1)
            if (effectiveElapsed < acc + dur) {
                activeIdx = i
                stepEnd = acc + dur
                break
            }
            acc += dur
        }

        if (activeIdx < 0) {
            val snap = OutdoorWorkoutSnapshot(
                workoutTitle = workout.title,
                stepIndex = steps.lastIndex,
                stepCount = steps.size,
                stepKind = steps.last().kind,
                targetW = 0,
                targetMinW = 0,
                targetMaxW = 0,
                remainingStepS = 0,
                totalRemainingS = 0,
                progressFraction = 1f,
                nextTargetW = null,
                zoneStatus = WorkoutPowerZoneStatus.NO_POWER,
                done = true,
            )
            val cue = if (!announcedFinished) {
                announcedFinished = true
                OutdoorWorkoutCue.Finished
            } else {
                null
            }
            return snap to cue
        }

        val step = steps[activeIdx]
        val targetW = targetWatts(step)
        val margin = kotlin.math.max(10, (targetW * 0.05).roundToInt())
        val minW = (targetW - margin).coerceAtLeast(0)
        val maxW = targetW + margin
        val remainingStep = (stepEnd - effectiveElapsed).coerceAtLeast(0)
        val totalRemaining = (totalDurationS - effectiveElapsed).coerceAtLeast(0)
        val nextW = steps.getOrNull(activeIdx + 1)?.let(::targetWatts)
        val zone = when {
            currentPowerW == null -> WorkoutPowerZoneStatus.NO_POWER
            currentPowerW < minW -> WorkoutPowerZoneStatus.BELOW
            currentPowerW > maxW -> WorkoutPowerZoneStatus.ABOVE
            else -> WorkoutPowerZoneStatus.IN_ZONE
        }

        val cue: OutdoorWorkoutCue? = when {
            activeIdx != lastAnnouncedStep -> {
                lastAnnouncedStep = activeIdx
                OutdoorWorkoutCue.StepStarted(
                    stepIndex = activeIdx,
                    kind = step.kind,
                    targetW = targetW,
                    durationS = step.durationS.coerceAtLeast(1),
                )
            }
            nextW != null && remainingStep in 1..10 && lastCountdownStep != activeIdx -> {
                lastCountdownStep = activeIdx
                OutdoorWorkoutCue.Countdown10s(nextW)
            }
            else -> null
        }

        return OutdoorWorkoutSnapshot(
            workoutTitle = workout.title,
            stepIndex = activeIdx,
            stepCount = steps.size,
            stepKind = step.kind,
            targetW = targetW,
            targetMinW = minW,
            targetMaxW = maxW,
            remainingStepS = remainingStep,
            totalRemainingS = totalRemaining,
            progressFraction = (effectiveElapsed.toFloat() / totalDurationS.toFloat()).coerceIn(0f, 1f),
            nextTargetW = nextW,
            zoneStatus = zone,
            done = false,
        ) to cue
    }

    /** Ueberspringt den aktuell laufenden Abschnitt. */
    fun skipStep(activeElapsedS: Int) {
        val steps = workout.steps
        val effectiveElapsed = (activeElapsedS + skippedSecondsOffset).coerceAtLeast(0)
        var acc = 0
        for (step in steps) {
            val dur = step.durationS.coerceAtLeast(1)
            if (effectiveElapsed < acc + dur) {
                skippedSecondsOffset += (acc + dur - effectiveElapsed)
                return
            }
            acc += dur
        }
    }

    private fun targetWatts(step: ErgStep): Int =
        (effectiveFtp * step.ftpFraction.coerceAtLeast(0.1)).roundToInt()
}

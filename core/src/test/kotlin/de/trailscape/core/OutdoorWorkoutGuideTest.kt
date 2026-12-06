package de.trailscape.core

import de.trailscape.core.indoor.ErgStep
import de.trailscape.core.indoor.ErgStepKind
import de.trailscape.core.indoor.ErgWorkout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OutdoorWorkoutGuideTest {

    private fun sampleWorkout() = ErgWorkout(
        title = "Sweet Spot",
        steps = listOf(
            ErgStep(ErgStepKind.WARMUP, durationS = 60, ftpFraction = 0.50),
            ErgStep(ErgStepKind.WORK, durationS = 120, ftpFraction = 0.90),
            ErgStep(ErgStepKind.COOLDOWN, durationS = 60, ftpFraction = 0.50),
        ),
    )

    @Test
    fun emitsStepTransitionsZoneStatusAndCountdown() {
        val ctrl = OutdoorWorkoutController(sampleWorkout(), ftpW = 200.0)

        val (snap0, cue0) = ctrl.tick(activeElapsedS = 0, currentPowerW = 100)
        assertEquals(0, snap0.stepIndex)
        assertEquals(100, snap0.targetW)
        assertEquals(WorkoutPowerZoneStatus.IN_ZONE, snap0.zoneStatus)
        assertIs<OutdoorWorkoutCue.StepStarted>(cue0)

        val (snapWarn, cueWarn) = ctrl.tick(activeElapsedS = 52, currentPowerW = 80)
        assertEquals(WorkoutPowerZoneStatus.BELOW, snapWarn.zoneStatus)
        val countdown = assertIs<OutdoorWorkoutCue.Countdown10s>(cueWarn)
        assertEquals(180, countdown.nextTargetW)

        val (snap1, cue1) = ctrl.tick(activeElapsedS = 60, currentPowerW = 210)
        assertEquals(1, snap1.stepIndex)
        assertEquals(180, snap1.targetW)
        assertEquals(WorkoutPowerZoneStatus.ABOVE, snap1.zoneStatus)
        assertIs<OutdoorWorkoutCue.StepStarted>(cue1)
    }

    @Test
    fun skipAdvancesImmediatelyToNextStepAndFinishes() {
        val ctrl = OutdoorWorkoutController(sampleWorkout(), ftpW = 200.0)
        ctrl.tick(activeElapsedS = 10, currentPowerW = 100)
        ctrl.skipStep(activeElapsedS = 10)

        val (snap1, _) = ctrl.tick(activeElapsedS = 10, currentPowerW = 180)
        assertEquals(1, snap1.stepIndex)

        val (snapDone, cueDone) = ctrl.tick(activeElapsedS = 300, currentPowerW = 100)
        assertTrue(snapDone.done)
        assertIs<OutdoorWorkoutCue.Finished>(cueDone)
    }
}

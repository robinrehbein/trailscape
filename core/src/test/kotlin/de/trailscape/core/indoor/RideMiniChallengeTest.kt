package de.trailscape.core.indoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RideMiniChallengeTest {

    @Test
    fun spawnsAndCompletesSprintSparkWithComboReward() {
        val engine = RideMiniChallengeEngine(
            firstSpawnMovingS = 10.0,
            cooldownMovingS = 20.0,
            offerWindowS = 30.0,
        )

        // Before spawn time -> nothing active
        val early = engine.step(
            dtS = 2.0,
            running = true,
            isSimMode = true,
            inActiveSegment = false,
            powerW = 180,
            ftpW = 200.0,
            cadenceRpm = 80,
            gradePct = 0.0,
            draftSavingsPct = 0,
            hasOtherRiders = false,
        )
        assertNull(early.active)

        // Advance to trigger spawn
        var activeRes = MiniChallengeStepResult()
        repeat(5) {
            activeRes = engine.step(
                dtS = 2.0,
                running = true,
                isSimMode = true,
                inActiveSegment = false,
                powerW = 180,
                ftpW = 200.0,
                cadenceRpm = 75,
                gradePct = 0.0,
                draftSavingsPct = 0,
                hasOtherRiders = false,
            )
        }
        assertNotNull(activeRes.active)
        assertEquals(MiniChallengeKind.SPRINT_SPARK, activeRes.active.kind)

        // Hold >= 115% FTP (230W) for 16s to complete
        var doneRes: MiniChallengeStepResult? = null
        repeat(16) {
            val res = engine.step(
                dtS = 1.0,
                running = true,
                isSimMode = true,
                inActiveSegment = false,
                powerW = 250,
                ftpW = 200.0,
                cadenceRpm = 95,
                gradePct = 0.0,
                draftSavingsPct = 0,
                hasOtherRiders = false,
            )
            if (res.completed != null) doneRes = res
        }
        assertNotNull(doneRes?.completed)
        assertEquals(MiniChallengeKind.SPRINT_SPARK, doneRes!!.completed!!.kind)
        assertEquals(1, doneRes!!.completed!!.comboCount)
        assertEquals(45L, doneRes!!.completed!!.bonusXp)
    }

    @Test
    fun suppressedDuringErgOrActiveSegmentAndExpiresGently() {
        val engine = RideMiniChallengeEngine(
            firstSpawnMovingS = 5.0,
            cooldownMovingS = 10.0,
            offerWindowS = 5.0,
        )
        // ERG mode never spawns
        repeat(10) {
            val res = engine.step(
                dtS = 1.0,
                running = true,
                isSimMode = false,
                inActiveSegment = false,
                powerW = 300,
                ftpW = 200.0,
                cadenceRpm = 90,
                gradePct = 0.0,
                draftSavingsPct = 0,
                hasOtherRiders = false,
            )
            assertNull(res.active)
        }

        engine.reset()
        // Spawn in SIM
        var res = MiniChallengeStepResult()
        repeat(6) {
            res = engine.step(1.0, true, true, false, 120, 200.0, 70, 0.0, 0, false)
        }
        assertNotNull(res.active)

        // Entering an active segment suppresses the mini-challenge cleanly
        val segSuppressed = engine.step(1.0, true, true, true, 250, 200.0, 90, 5.0, 0, false)
        assertNull(segSuppressed.active)
        assertTrue(segSuppressed.completed == null)
    }

    @Test
    fun switchingFromSimToErgClearsActiveMiniChallengeAndMaxComboDropsMatchUi() {
        val engine = RideMiniChallengeEngine(
            firstSpawnMovingS = 2.0,
            cooldownMovingS = 2.0,
            offerWindowS = 30.0,
        )
        // Spawn in SIM
        var active: MiniChallengeStepResult = MiniChallengeStepResult()
        repeat(3) {
            active = engine.step(1.0, true, true, false, 120, 200.0, 70, 0.0, 0, false)
        }
        assertNotNull(active.active)

        // Switching to ERG must immediately clear the active free-ride challenge
        val inErg = engine.step(1.0, true, false, false, 200, 200.0, 85, 0.0, 0, false)
        assertNull(inErg.active)

        // Complete 4 consecutive challenges to verify max-combo UI reward matches awarded Drops
        engine.reset()
        var lastShownDrops = 0L
        var lastAwardedDrops = 0L
        repeat(4) {
            var spawned: ActiveMiniChallenge? = null
            var guard = 0
            while (spawned == null && guard++ < 20) {
                spawned = engine.step(1.0, true, true, false, 120, 200.0, 70, 0.0, 0, false).active
            }
            assertNotNull(spawned)
            lastShownDrops = spawned.rewardDrops
            var outcome: MiniChallengeOutcome? = null
            guard = 0
            while (outcome == null && guard++ < 40) {
                outcome = engine.step(1.0, true, true, false, 280, 200.0, 90, 0.0, 10, false).completed
            }
            assertNotNull(outcome)
            lastAwardedDrops = outcome.bonusDrops
            assertEquals(lastShownDrops, lastAwardedDrops)
        }
    }
}

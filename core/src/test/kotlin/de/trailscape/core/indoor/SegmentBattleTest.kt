package de.trailscape.core.indoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SegmentBattleTest {

    @Test
    fun benchmarkTargetsOrderGoldFasterThanSilverFasterThanBronze() {
        val climbTargets = SegmentBattle.benchmarkTargets(
            lengthM = 1_200.0,
            avgGradePct = 6.5,
            isClimb = true,
            ftpW = 240.0,
            massKg = 75.0,
        )
        assertTrue(climbTargets.goldSec < climbTargets.silverSec)
        assertTrue(climbTargets.silverSec < climbTargets.bronzeSec)

        val sprintTargets = SegmentBattle.benchmarkTargets(
            lengthM = 300.0,
            avgGradePct = 0.0,
            isClimb = false,
            ftpW = 240.0,
            massKg = 75.0,
        )
        assertTrue(sprintTargets.goldSec in 15..35, "Unexpected 300m sprint gold time: ${sprintTargets.goldSec}")
        assertTrue(sprintTargets.goldSec < sprintTargets.silverSec)
    }

    @Test
    fun evaluateFinishTracksLeaderboardPrCrownAndJsonRoundTrip() {
        val targets = SegmentRivalTargets(goldSec = 60, silverSec = 70, bronzeSec = 80)
        val key = SegmentBattle.segmentKey("test_world", "climb_1")
        var board = SegmentLeaderboard()

        // First effort beats gold rival -> PR + Crown!
        val (first, board1) = SegmentBattle.evaluateFinish(
            segmentId = "climb_1",
            segmentName = "Berg",
            isClimb = true,
            segmentKey = key,
            elapsedSec = 58,
            avgWatts = 285,
            nowMs = 1_000L,
            leaderboard = board,
            targets = targets,
        )
        board = board1
        assertEquals(1, first.rank)
        assertTrue(first.isNewPr)
        assertTrue(first.isCrown)
        assertEquals(SegmentBattle.CROWN_BONUS_XP, first.bonusXp)
        assertEquals(SegmentBattle.CROWN_BONUS_DROPS, first.bonusDrops)

        // Second slower effort -> Rank 2, no crown, podium reward
        val (second, board2) = SegmentBattle.evaluateFinish(
            segmentId = "climb_1",
            segmentName = "Berg",
            isClimb = true,
            segmentKey = key,
            elapsedSec = 64,
            avgWatts = 250,
            nowMs = 2_000L,
            leaderboard = board,
            targets = targets,
        )
        board = board2
        assertEquals(2, second.rank)
        assertFalse(second.isNewPr)
        assertFalse(second.isCrown)
        assertEquals(SegmentBattle.PODIUM_BONUS_XP, second.bonusXp)

        // Live delta check halfway through
        val (target, delta) = SegmentBattle.liveTargetAndDeltaSec(key, board, targets, progress = 0.5f, elapsedSec = 26)
        assertEquals(58, target)
        assertNotNull(delta)
        assertEquals(-3, delta)

        // Serialization round-trip
        val restored = SegmentLeaderboard.fromJson(board.toJson())
        assertEquals(board, restored)
    }

    @Test
    fun evaluateFinishRanksNonTopFiveAttemptsAccurately() {
        val targets = SegmentRivalTargets(goldSec = 60, silverSec = 70, bronzeSec = 80)
        val key = SegmentBattle.segmentKey("test_world", "climb_top5")
        var board = SegmentLeaderboard()
        for (i in 1..5) {
            board = board.record(key, SegmentAttempt(timeSec = 50 + i * 2, avgWatts = 260, timestampMs = i * 1_000L))
        }
        val (sixth, updated) = SegmentBattle.evaluateFinish(
            segmentId = "climb_top5",
            segmentName = "Berg",
            isClimb = true,
            segmentKey = key,
            elapsedSec = 90,
            avgWatts = 200,
            nowMs = 9_000L,
            leaderboard = board,
            targets = targets,
        )
        assertEquals(6, sixth.rank)
        assertFalse(sixth.isNewPr)
        assertFalse(sixth.isCrown)
        assertEquals(SegmentLeaderboard.MAX_ENTRIES_PER_SEGMENT, updated.attemptsFor(key).size)
    }
}

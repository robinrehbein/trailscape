package de.trailscape.app.navigation

import de.trailscape.app.ui.map.MapTestStrings
import de.trailscape.app.ui.map.computeOfflineStorageSummary
import de.trailscape.core.TurnRichtung
import de.trailscape.core.i18n.AppLanguage
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Pure-JVM tests for [VoiceGuidancePlanner], localized voice cue formatting,
 * and [computeOfflineStorageSummary].
 */
class OutdoorVoiceNavigatorTest {

    private val tempRoot: File = createTempDirectory("outdoor-voice-offline-test").toFile()

    @AfterTest
    fun cleanup() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun `pre-announcement triggers in 120 to 220m window and formats DE and EN`() {
        val planner = VoiceGuidancePlanner()
        val turn = TurnInstruction(turnIndex = 4, direction = TurnRichtung.LINKS)

        // Too far away -> silent
        assertNull(
            planner.plan(
                VoiceNavigationState(
                    nextTurnInstruction = turn,
                    distanceToTurnM = 280.0,
                ),
                nowMs = 1_000L,
            ),
        )

        // Inside 120..220 m -> pre-announcement
        val cue = planner.plan(
            VoiceNavigationState(
                nextTurnInstruction = turn,
                distanceToTurnM = 150.0,
            ),
            nowMs = 2_000L,
        )
        val pre = assertIs<VoiceCue.PreAnnouncement>(cue)
        assertEquals(4, pre.turnIndex)
        assertEquals(TurnRichtung.LINKS, pre.direction)
        assertEquals(150, pre.distanceM)
        assertEquals("In 150 Metern links abbiegen", formatVoiceCue(pre, AppLanguage.DE))
        assertEquals("In 150 metres, turn left", formatVoiceCue(pre, AppLanguage.EN))
        assertEquals("In 150 Metern links abbiegen", MapTestStrings.de(pre.toUiText()))
        assertEquals("In 150 metres, turn left", MapTestStrings.en(pre.toUiText()))
    }

    @Test
    fun `immediate turn cue triggers at or below 35m`() {
        val planner = VoiceGuidancePlanner()
        val turn = TurnInstruction(turnIndex = 7, direction = TurnRichtung.LINKS)

        // Between 35 m and 120 m without pre-announcement -> silent
        assertNull(
            planner.plan(
                VoiceNavigationState(
                    nextTurnInstruction = turn,
                    distanceToTurnM = 80.0,
                ),
                nowMs = 1_000L,
            ),
        )

        // At <= 35 m -> immediate cue
        val cue = planner.plan(
            VoiceNavigationState(
                nextTurnInstruction = turn,
                distanceToTurnM = 35.0,
            ),
            nowMs = 2_000L,
        )
        val immediate = assertIs<VoiceCue.ImmediateTurn>(cue)
        assertEquals(7, immediate.turnIndex)
        assertEquals(TurnRichtung.LINKS, immediate.direction)
        assertEquals("Jetzt links abbiegen", formatVoiceCue(immediate, AppLanguage.DE))
        assertEquals("Turn left now", formatVoiceCue(immediate, AppLanguage.EN))
        assertEquals("Jetzt links abbiegen", MapTestStrings.de(immediate.toUiText()))
        assertEquals("Turn left now", MapTestStrings.en(immediate.toUiText()))
    }

    @Test
    fun `deduplication prevents repeating same turn at same stage`() {
        val planner = VoiceGuidancePlanner()
        val turn1 = TurnInstruction(turnIndex = 1, direction = TurnRichtung.RECHTS)
        val turn2 = TurnInstruction(turnIndex = 2, direction = TurnRichtung.KEHRE_LINKS)

        // Pre-announcement spoken once
        assertIs<VoiceCue.PreAnnouncement>(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 190.0), nowMs = 1_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 155.0), nowMs = 2_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 125.0), nowMs = 3_000L),
        )

        // Immediate cue spoken once
        assertIs<VoiceCue.ImmediateTurn>(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 32.0), nowMs = 4_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 15.0), nowMs = 5_000L),
        )
        // Even if GPS jitters backward to 140 m, pre-announcement does not replay
        assertNull(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 140.0), nowMs = 6_000L),
        )

        // Next turn index announces cleanly
        assertIs<VoiceCue.PreAnnouncement>(
            planner.plan(VoiceNavigationState(turn2, distanceToTurnM = 160.0), nowMs = 7_000L),
        )

        // Reset allows re-announcing from scratch
        planner.reset()
        assertIs<VoiceCue.PreAnnouncement>(
            planner.plan(VoiceNavigationState(turn1, distanceToTurnM = 160.0), nowMs = 8_000L),
        )
    }

    @Test
    fun `off-route alert is rate-limited by cooldown`() {
        val planner = VoiceGuidancePlanner(offRouteCooldownMs = 30_000L)
        val turn = TurnInstruction(turnIndex = 3, direction = TurnRichtung.LINKS)

        // First off-route triggers immediately even at timestamp 0; turns suppressed off-route
        assertEquals(
            VoiceCue.OffRoute,
            planner.plan(VoiceNavigationState(turn, distanceToTurnM = 20.0, offRoute = true), nowMs = 0L),
        )
        // Repeated updates within 30s are suppressed
        assertNull(
            planner.plan(VoiceNavigationState(turn, distanceToTurnM = 20.0, offRoute = true), nowMs = 10_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(turn, distanceToTurnM = 20.0, offRoute = true), nowMs = 29_999L),
        )
        // After cooldown expires, off-route alert fires again
        assertEquals(
            VoiceCue.OffRoute,
            planner.plan(VoiceNavigationState(turn, distanceToTurnM = 20.0, offRoute = true), nowMs = 30_000L),
        )
        assertEquals("Du bist abseits der Route.", MapTestStrings.de(VoiceCue.OffRoute.toUiText()))
        assertEquals("You’re off route.", MapTestStrings.en(VoiceCue.OffRoute.toUiText()))
    }

    @Test
    fun `arrival announcement plays once`() {
        val planner = VoiceGuidancePlanner()
        assertEquals(
            VoiceCue.Arrival,
            planner.plan(VoiceNavigationState(arrived = true), nowMs = 1_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(arrived = true), nowMs = 2_000L),
        )
        assertEquals("Ziel erreicht.", MapTestStrings.de(VoiceCue.Arrival.toUiText()))
        assertEquals("You’ve arrived.", MapTestStrings.en(VoiceCue.Arrival.toUiText()))
    }

    @Test
    fun `mute suppresses all speech events`() {
        val planner = VoiceGuidancePlanner()
        val turn = TurnInstruction(turnIndex = 5, direction = TurnRichtung.RECHTS)

        assertNull(
            planner.plan(VoiceNavigationState(turn, distanceToTurnM = 150.0, muted = true), nowMs = 1_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(turn, distanceToTurnM = 25.0, muted = true), nowMs = 2_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(offRoute = true, muted = true), nowMs = 3_000L),
        )
        assertNull(
            planner.plan(VoiceNavigationState(arrived = true, muted = true), nowMs = 4_000L),
        )

        // Unmuting enables speech immediately
        assertEquals(
            VoiceCue.OffRoute,
            planner.plan(VoiceNavigationState(offRoute = true, muted = false), nowMs = 5_000L),
        )
    }

    @Test
    fun `computeOfflineStorageSummary calculates bytes MB and file count across dirs`() {
        val tilesDir = File(tempRoot, "tiles").apply { mkdirs() }
        val nestedTilesDir = File(tilesDir, "14/8516").apply { mkdirs() }
        val segmentsDir = File(tempRoot, "segments").apply { mkdirs() }
        val missingDir = File(tempRoot, "does-not-exist")

        val mib = 1024 * 1024
        File(nestedTilesDir, "5480.pbf").writeBytes(ByteArray(2 * mib))
        File(nestedTilesDir, "5481.pbf").writeBytes(ByteArray(3 * mib))
        File(segmentsDir, "E10_N50.rd5").writeBytes(ByteArray(5 * mib))

        // Include duplicate directory entry and missing directory to verify resilience
        val summary = computeOfflineStorageSummary(listOf(tilesDir, segmentsDir, missingDir, tilesDir))

        assertEquals(3, summary.fileCount)
        assertEquals(10L * mib, summary.totalBytes)
        assertEquals(10.0, summary.totalMb, 1e-6)
        assertEquals(3, summary.totalItems)
    }
}

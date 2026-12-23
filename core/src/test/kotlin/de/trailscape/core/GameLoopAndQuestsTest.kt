package de.trailscape.core

import de.trailscape.core.indoor.ErgStarTracker
import de.trailscape.core.indoor.ErgState
import de.trailscape.core.indoor.RiderProgression
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GameLoopAndQuestsTest {

    @Test
    fun dailyQuestsComputeProgressAndHonorClaimedIds() {
        val date = LocalDate.of(2026, 6, 10)
        val tsToday = date.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val tsYesterday = date.minusDays(1).atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        val rides = listOf(
            Ride(
                id = "r1",
                name = "Morning Loop",
                createdAt = tsToday,
                stats = RideStats(distanceKm = 32.0, ascentM = 550.0, descentM = 550.0, durationS = 3600, movingTimeS = 3400),
                points = emptyList(),
            ),
            Ride(
                id = "r2",
                name = "Yesterday",
                createdAt = tsYesterday,
                stats = RideStats(distanceKm = 80.0, ascentM = 1200.0, descentM = 1200.0, durationS = 7200, movingTimeS = 7000),
                points = emptyList(),
            ),
        )

        val q1Id = "q_dist_$date"
        val quests = GameQuestsAndShop.dailyQuestsFor(
            date = date,
            rides = rides,
            newTilesToday = 3,
            claimedIds = setOf(q1Id),
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(3, quests.size)
        assertTrue(quests[0].completed)
        assertTrue(quests[0].claimed)
        assertEquals(32.0, quests[0].progress, 0.01)

        assertTrue(quests[1].completed)
        assertFalse(quests[1].claimed)
        assertEquals(550.0, quests[1].progress, 0.01)

        assertTrue(quests[2].completed)
        assertEquals(1f, quests[2].fraction, 0.001f)
    }

    @Test
    fun shopCatalogIncludesNeonTronBikeUnlockedAt50000m() {
        val tron = GameQuestsAndShop.shopCatalog.firstOrNull { it.isTron }
        assertNotNull(tron)
        assertEquals(50_000.0, tron.freeAtLifetimeAscentM!!, 0.1)
        assertEquals(5, tron.aeroStars)
        assertEquals(5, tron.weightStars)
    }

    @Test
    fun computeRideLootAwardsXpDropsAndDetectsLevelUp() {
        val before = RiderProgression(totalXp = 950L, totalDrops = 100L)
        val loot = GameQuestsAndShop.computeRideLoot(
            distanceKm = 15.0,
            ascentM = 300.0,
            newTilesCount = 4,
            before = before,
        )
        assertEquals(300L, loot.distanceXp)
        assertEquals(30L, loot.ascentXp)
        assertEquals(100L, loot.newTilesXp)
        assertEquals(430L, loot.totalXpGained)
        assertTrue(loot.dropsGained > 0L)
        assertTrue(loot.leveledUp)
        assertTrue(loot.levelAfter > loot.levelBefore)
    }

    @Test
    fun ergStarTrackerEarnsGoldStarsAndCombosOnTarget() {
        val tracker = ErgStarTracker()
        var state = tracker.step(ErgState(stepIndex = 0, targetW = 200, stepRemainingS = 10, done = false), 205)
        repeat(9) {
            state = tracker.step(ErgState(stepIndex = 0, targetW = 200, stepRemainingS = 9 - it, done = false), 198)
        }
        assertTrue(state.onTarget)
        assertEquals(1f, state.currentFill, 0.001f)
        assertEquals(0, state.starsEarned)

        state = tracker.step(ErgState(stepIndex = 1, targetW = 250, stepRemainingS = 60, done = false), 250)
        assertTrue(state.justEarnedStar)
        assertEquals(1, state.starsEarned)
        assertEquals(1, state.combo)

        repeat(10) {
            state = tracker.step(ErgState(stepIndex = 1, targetW = 250, stepRemainingS = 50 - it, done = false), 100)
        }
        state = tracker.step(ErgState(stepIndex = 2, targetW = 150, stepRemainingS = 60, done = false), 150)
        assertFalse(state.justEarnedStar)
        assertEquals(1, state.starsEarned)
        assertEquals(0, state.combo)
    }

    @Test
    fun outdoorGameLoopConquersNewTilesOnceAndDetectsClimbBoss() {
        val existingTile = OutdoorGameLoop.tileKeyZ14(48.137, 11.575)
        val loop = OutdoorGameLoop(previouslyExploredTiles = setOf(existingTile))

        val s0 = loop.update(nowMs = 1000L, lat = 48.137, lon = 11.575, eleM = 500.0, distanceKm = 0.2, gradePct = 1.0)
        assertEquals(0, s0.newTilesConquered)
        assertEquals(0L, s0.sessionXp)
        assertFalse(s0.inClimbBoss)

        val s1 = loop.update(nowMs = 2000L, lat = 48.200, lon = 11.650, eleM = 510.0, distanceKm = 1.1, gradePct = 6.0)
        assertEquals(1, s1.newTilesConquered)
        assertEquals(45L, s1.sessionXp)
        assertNotNull(s1.recentToast)
        assertFalse(s1.inClimbBoss)

        val s2 = loop.update(nowMs = 3000L, lat = 48.200, lon = 11.650, eleM = 525.0, distanceKm = 1.3, gradePct = 6.5)
        assertEquals(1, s2.newTilesConquered)
        assertEquals(45L, s2.sessionXp)
        assertTrue(s2.inClimbBoss)
        assertEquals(15.0, s2.climbGainM, 0.1)
    }

    @Test
    fun outdoorGameLoopKeyMatchesStoredExplorerTiles() {
        // Vier Quadranten: Der gespeicherte Bestand (ExplorerTile) und die
        // laufende Fahrt muessen auf denselben Schluessel kommen.
        for ((lat, lon) in listOf(48.137 to 11.575, -33.87 to 151.21, 40.71 to -74.0, -22.9 to -43.2)) {
            val stored = explorerTilesForTrack(listOf(TrackPoint(lat, lon))).single()
            assertEquals(OutdoorGameLoop.tileKey(stored), OutdoorGameLoop.tileKeyZ14(lat, lon))
        }
        assertEquals((8718L shl 20) or 5685L, OutdoorGameLoop.tileKey(ExplorerTile(8718, 5685)))
    }
}

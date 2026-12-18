package de.trailscape.core

import de.trailscape.core.indoor.RiderProgression
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RouteMasteryTest {

    private fun sampleRide(
        id: String,
        daysAgo: Long = 0L,
        distanceKm: Double = 25.0,
        ascentM: Double = 400.0,
        indoor: Boolean = true,
    ): RideInfo = RideSummary(
        id = id,
        name = "Test $id",
        createdAt = LocalDate.of(2026, 12, 7).minusDays(daysAgo).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        updatedAt = LocalDate.of(2026, 12, 7).minusDays(daysAgo).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        pointCount = 100,
        stats = RideStats(
            distanceKm = distanceKm,
            ascentM = ascentM,
            descentM = ascentM,
            durationS = 3600,
            movingTimeS = 3500,
        ),
        indoor = indoor,
    )

    @Test
    fun tiersAndMasteryForKeyReflectCompletionsAndBadges() {
        assertEquals(MasteryTier.NONE, RouteMastery.tierForCount(0))
        assertEquals(MasteryTier.BRONZE, RouteMastery.tierForCount(1))
        assertEquals(MasteryTier.SILVER, RouteMastery.tierForCount(3))
        assertEquals(MasteryTier.GOLD, RouteMastery.tierForCount(5))
        assertEquals(MasteryTier.LEGEND, RouteMastery.tierForCount(10))

        val info = RouteMastery.masteryForKey("route:1", completedRoutes = setOf("route:1"))
        assertTrue(info.hasBadge)
        assertEquals(MasteryTier.BRONZE, info.tier)
        assertEquals(1, info.completions)
    }

    @Test
    fun evaluatesTwelveBadgesAndEverestProgressAccurately() {
        val today = LocalDate.of(2026, 12, 7)
        val rides = listOf(
            sampleRide("r1", daysAgo = 0L, ascentM = 1200.0, indoor = true),
            sampleRide("r2", daysAgo = 7L, ascentM = 4000.0, indoor = false),
            sampleRide("r3", daysAgo = 14L, ascentM = 4000.0, indoor = true),
            sampleRide("r4", daysAgo = 21L, ascentM = 300.0, indoor = false),
        )
        val everest = RouteMastery.everestProgress(rides)
        assertEquals(9500.0, everest.lifetimeAscentM, 0.1)
        assertTrue(everest.everestDone)
        assertFalse(everest.tronDone)

        val badges = RouteMastery.evaluateBadges(
            rides = rides,
            progression = RiderProgression(
                totalXp = 5000L,
                totalDrops = 2000L,
                completedRoutes = setOf("r1", "r2"),
            ),
            totalCrowns = 1,
            uniqueTilesCount = 30,
            familiarGroups = listOf(
                FamiliarRouteGroup(
                    id = "g1",
                    representativeRideId = "r2",
                    bestRideId = "r2",
                    latestRideId = "r1",
                    name = "Hausrunde",
                    distanceKm = 25.0,
                    ascentM = 400.0,
                    totalCount = 5,
                    outdoorCount = 2,
                    indoorCount = 3,
                    bestMovingTimeS = 3400,
                    latestMovingTimeS = 3500,
                    latestAtMs = 0L,
                    isPinned = true,
                    rideIds = listOf("r1", "r2"),
                ),
            ),
            today = today,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(12, badges.size)
        val unlockedIds = badges.filter { it.unlocked }.map { it.id }.toSet()
        assertTrue("badge_route_1" in unlockedIds)
        assertTrue("badge_dual_world" in unlockedIds)
        assertTrue("badge_home_gold" in unlockedIds)
        assertTrue("badge_tiles_25" in unlockedIds)
        assertTrue("badge_climb_1000" in unlockedIds)
        assertTrue("badge_everest" in unlockedIds)
        assertTrue("badge_streak_4" in unlockedIds)
        assertTrue("badge_crown_1" in unlockedIds)
        assertFalse("badge_tron_legend" in unlockedIds)
    }
}

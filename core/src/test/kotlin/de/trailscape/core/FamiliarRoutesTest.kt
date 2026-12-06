package de.trailscape.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamiliarRoutesTest {

    private fun loopPoints(centerLat: Double, centerLon: Double, radiusDeg: Double = 0.015, count: Int = 40): List<TrackPoint> =
        (0..count).map { i ->
            val angle = 2.0 * Math.PI * i / count
            TrackPoint(
                lat = centerLat + radiusDeg * sin(angle),
                lon = centerLon + radiusDeg * cos(angle),
                ele = 120.0,
            )
        }

    private fun rideSummary(
        id: String,
        name: String,
        createdAt: Long,
        distanceKm: Double = 9.5,
        ascentM: Double = 110.0,
        movingTimeS: Int? = 1800,
        indoor: Boolean = false,
        planned: Boolean = false,
        pointCount: Int = 41,
    ) = RideSummary(
        id = id,
        name = name,
        createdAt = createdAt,
        updatedAt = createdAt,
        pointCount = pointCount,
        stats = RideStats(
            distanceKm = distanceKm,
            ascentM = ascentM,
            descentM = ascentM,
            durationS = movingTimeS,
            movingTimeS = movingTimeS,
        ),
        planned = planned,
        indoor = indoor,
    )

    @Test
    fun groupsOutdoorAndIndoorRidesOfSameLoopAndPrefersOutdoorBestTime() {
        val loopA = routeSignature(loopPoints(51.0, 13.7))!!
        val loopB = routeSignature(loopPoints(51.5, 13.7))!!

        val rides = listOf(
            rideSummary("out-1", "Hausrunde", 1000L, movingTimeS = 2000),
            rideSummary("out-2", "Hausrunde Schnell", 2000L, movingTimeS = 1750),
            rideSummary("in-1", "Indoor · Hausrunde", 3000L, movingTimeS = 1500, indoor = true),
            rideSummary("other", "Einmalig", 4000L, movingTimeS = 1900),
        )
        val sigs = mapOf(
            "out-1" to loopA,
            "out-2" to loopA,
            "in-1" to loopA,
            "other" to loopB,
        )

        val groups = groupFamiliarRoutes(rides, sigs)
        assertEquals(1, groups.size)
        val g = groups.first()
        assertEquals(3, g.totalCount)
        assertEquals(2, g.outdoorCount)
        assertEquals(1, g.indoorCount)
        // Bestzeit kommt aus Outdoor-Bestzeit (1750 s), nicht virtueller Indoor-Zeit (1500 s)
        assertEquals("out-2", g.bestRideId)
        assertEquals(1750, g.bestMovingTimeS)
        assertEquals("Indoor · Hausrunde", g.name)
        assertEquals("in-1", g.latestRideId)
        assertFalse(g.isPinned)
    }

    @Test
    fun pinnedSingleRideOrPlannedRouteAppearsAndSortsFirst() {
        val loopA = routeSignature(loopPoints(51.0, 13.7))!!
        val loopB = routeSignature(loopPoints(51.5, 13.7))!!

        val rides = listOf(
            rideSummary("a1", "Oft gefahren 1", 1000L, movingTimeS = 1800),
            rideSummary("a2", "Oft gefahren 2", 2000L, movingTimeS = 1700),
            rideSummary("plan-fav", "Lieblingsplanung", 500L, movingTimeS = null, planned = true),
            rideSummary("short-fav", "Kurzer Favorit", 300L, distanceKm = 1.2, movingTimeS = 300),
        )
        val sigs = mapOf(
            "a1" to loopA,
            "a2" to loopA,
            "plan-fav" to loopB,
        )

        val groups = groupFamiliarRoutes(rides, sigs, pinnedIds = setOf("plan-fav", "short-fav"))
        assertEquals(3, groups.size)
        assertTrue(groups[0].isPinned)
        assertTrue(groups[1].isPinned)
        assertFalse(groups[2].isPinned)
        assertEquals("a2", groups[2].bestRideId)

        val planGroup = groups.first { it.representativeRideId == "plan-fav" }
        assertEquals(0, planGroup.totalCount)
        assertNull(planGroup.bestRideId)

        val shortGroup = groups.first { it.representativeRideId == "short-fav" }
        assertEquals(1, shortGroup.totalCount)
        assertEquals("short-fav", shortGroup.bestRideId)
    }

    @Test
    fun oneWayOutAndBackStaySeparate() {
        val outPts = (0..30).map { i -> TrackPoint(51.0 + i * 0.002, 13.7, 100.0) }
        val backPts = outPts.reversed()
        val sigOut = routeSignature(outPts)!!
        val sigBack = routeSignature(backPts)!!

        val rides = listOf(
            rideSummary("hin-1", "Pendeln Hin", 1000L),
            rideSummary("rueck-1", "Pendeln Zurueck", 2000L),
        )
        val sigs = mapOf("hin-1" to sigOut, "rueck-1" to sigBack)

        val groups = groupFamiliarRoutes(rides, sigs)
        assertEquals(0, groups.size)
    }
}

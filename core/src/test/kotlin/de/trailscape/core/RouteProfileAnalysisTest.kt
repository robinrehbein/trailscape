package de.trailscape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RouteProfileAnalysisTest {

    @Test
    fun mergesAdjacentSurfaceBandsAndResolvesFraction() {
        val sections = listOf(
            RouteWaySection(lengthM = 300.0, wayTags = "highway=secondary surface=asphalt"),
            RouteWaySection(lengthM = 200.0, wayTags = "highway=cycleway surface=paved"),
            RouteWaySection(lengthM = 500.0, wayTags = "highway=track surface=gravel"),
        )

        val bands = surfaceBandsFromWaySections(sections)
        assertEquals(2, bands.size)
        assertEquals(SurfaceClass.PAVED, bands[0].surfaceClass)
        assertEquals(0f, bands[0].startFraction, 0.001f)
        assertEquals(0.5f, bands[0].endFraction, 0.01f)
        assertEquals(SurfaceClass.UNPAVED, bands[1].surfaceClass)
        assertEquals(1f, bands[1].endFraction, 0.001f)

        assertEquals(SurfaceClass.PAVED, surfaceAtFraction(bands, 0.25f))
        assertEquals(SurfaceClass.UNPAVED, surfaceAtFraction(bands, 0.75f))
    }

    @Test
    fun detectsPlannedClimbOnRisingTrack() {
        // 1.5 km at ~7% average gradient (~105m gain)
        val pts = (0..15).map { i ->
            TrackPoint(
                lat = 47.0 + i * 0.0009, // ~100 m per step
                lon = 11.0,
                ele = 500.0 + i * 7.0,
            )
        }
        val climbs = detectPlannedClimbs(pts)
        assertTrue(climbs.isNotEmpty())
        assertTrue(climbs.first().gainM >= 80.0)
        assertTrue(climbs.first().avgGradePct >= 5.0)
    }

    @Test
    fun computesReasonableLocalGradeAtPoint() {
        val distM = doubleArrayOf(0.0, 50.0, 100.0, 150.0)
        val eleM = doubleArrayOf(100.0, 105.0, 110.0, 115.0)
        val grade = localGradePctAt(distM, eleM, index = 1)
        assertNotNull(grade)
        assertEquals(10.0, grade, 0.5)
    }
}

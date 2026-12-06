package de.trailscape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutdoorLiveGhostTest {

    @Test
    fun `OutdoorGhostTracker interpolates delta against past ride`() {
        // 4 Punkte im Abstand von je ~111 m (ca. 333 m gesamt), alle 10 s -> 30 s total
        val ref = (0..3).map { i ->
            TrackPoint(lat = 51.0 + i * 0.001, lon = 13.7, time = 1_000_000L + i * 10_000L)
        }
        val tracker = OutdoorGhostTracker(ref)
        assertTrue(tracker.isAvailable)
        assertEquals(30, tracker.totalDurationS)

        val midDist = tracker.totalDistanceM / 2.0
        // Nach 12 s bei halber Strecke (Referenz war 15 s) -> 3 s schneller (-3)
        val delta = tracker.evaluate(midDist, currentElapsedS = 12)
        assertNotNull(delta)
        assertEquals(15, delta.referenceElapsedS)
        assertEquals(-3, delta.deltaS)
        assertEquals(27, delta.projectedTotalS)
    }

    @Test
    fun `OutdoorSegmentTracker tracks approach, active climb and finish`() {
        val path = (0..10).map { i -> TrackPoint(lat = 51.0 + i * 0.0005, lon = 13.7) }
        val seg = ClimbSegment(
            id = "seg-1",
            name = "Bergtest",
            path = path,
            distanceM = 550.0,
            ascentM = 45.0,
            efforts = listOf(
                SegmentEffort("r1", 100L, 100L, timeS = 100, distanceM = 550.0, ascentM = 45.0),
            ),
        )
        val tracker = OutdoorSegmentTracker(listOf(seg))

        // 1. Annaeherung (~111 m suedlich vom Start)
        val approach = tracker.update(51.0 - 0.001, 13.7, nowMs = 1_000L)
        assertNotNull(approach)
        assertEquals(LiveSegmentPhase.APPROACHING, approach.phase)

        // 2. Startpunkt erreicht
        val started = tracker.update(path.first().lat, path.first().lon, nowMs = 10_000L)
        assertNotNull(started)
        assertEquals(LiveSegmentPhase.ACTIVE, started.phase)
        assertEquals(0f, started.progressFraction)

        // 3. Mitte nach 40 s (Referenz waere 50 s bei 50 % -> -10 s)
        val mid = tracker.update(path[5].lat, path[5].lon, nowMs = 50_000L)
        assertNotNull(mid)
        assertEquals(LiveSegmentPhase.ACTIVE, mid.phase)
        assertEquals(40, mid.elapsedS)
        assertEquals(-10, mid.deltaS)

        // 4. Zielpunkt nach 90 s (-10 s gegen 100 s Bestzeit)
        val fin = tracker.update(path.last().lat, path.last().lon, nowMs = 100_000L)
        assertNotNull(fin)
        assertEquals(LiveSegmentPhase.FINISHED, fin.phase)
        assertEquals(90, fin.elapsedS)
        assertEquals(-10, fin.deltaS)

        // Nach Ablauf der Anzeige-Haltezeit wieder null
        assertNull(tracker.update(51.02, 13.7, nowMs = 120_000L))
    }
}

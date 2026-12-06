package de.trailscape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OffRouteReroutingTest {

    private fun straightRoute(count: Int, stepLat: Double = 0.001): List<TrackPoint> =
        (0 until count).map { i -> TrackPoint(lat = 51.0 + i * stepLat, lon = 13.7) }

    @Test
    fun `chooseRejoinIndex advances ahead by lookahead distance`() {
        val route = straightRoute(20) // ~111 m pro Schritt
        val rejoin = chooseRejoinIndex(route, nearestIndex = 2, lookaheadM = 350.0)
        // 4 Schritte ~444 m >= 350 m -> Index 6
        assertEquals(6, rejoin)

        // Nahe am Ziel klemmt auf letztem Punkt
        assertEquals(route.lastIndex, chooseRejoinIndex(route, nearestIndex = 18, lookaheadM = 350.0))
    }

    @Test
    fun `spliceReroute merges detour and original tail without duplicate junction`() {
        val original = straightRoute(10)
        val detour = listOf(
            TrackPoint(51.001, 13.702),
            original[4], // exakt gleicher Punkt wie rejoinIndex = 4
        )
        val merged = spliceReroute(detour, original, rejoinIndex = 4)
        // detour (2) + original[5..9] (5) = 7 Punkte
        assertEquals(7, merged.size)
        assertEquals(original.last(), merged.last())
    }

    @Test
    fun `RerouteController respects offRoute, distance, cooldown and error backoff`() {
        val ctrl = RerouteController(cooldownMs = 20_000L, errorBackoffMs = 35_000L, minDistanceM = 65.0)
        val onRoute = NavState(nearestIndex = 0, distanceToRouteM = 10.0, doneKm = 1.0, remainingKm = 9.0, offRoute = false)
        val nearOff = NavState(nearestIndex = 0, distanceToRouteM = 50.0, doneKm = 1.0, remainingKm = 9.0, offRoute = true)
        val farOff = NavState(nearestIndex = 0, distanceToRouteM = 80.0, doneKm = 1.0, remainingKm = 9.0, offRoute = true)

        assertFalse(ctrl.shouldReroute(onRoute, 1_000L, inFlight = false))
        assertFalse(ctrl.shouldReroute(nearOff, 1_000L, inFlight = false))
        assertTrue(ctrl.shouldReroute(farOff, 1_000L, inFlight = false))
        assertFalse(ctrl.shouldReroute(farOff, 1_000L, inFlight = true))

        ctrl.markStarted(1_000L)
        ctrl.markFinished(success = true, nowMs = 2_000L)
        assertFalse(ctrl.shouldReroute(farOff, 15_000L, inFlight = false))
        assertTrue(ctrl.shouldReroute(farOff, 22_000L, inFlight = false))

        ctrl.markStarted(22_000L)
        ctrl.markFinished(success = false, nowMs = 23_000L)
        assertFalse(ctrl.shouldReroute(farOff, 50_000L, inFlight = false))
        assertTrue(ctrl.shouldReroute(farOff, 58_000L, inFlight = false))

        ctrl.reset()
        assertTrue(ctrl.shouldReroute(farOff, 58_100L, inFlight = false))
    }
}

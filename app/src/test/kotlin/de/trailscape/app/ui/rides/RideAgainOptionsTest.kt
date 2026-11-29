package de.trailscape.app.ui.rides

import de.trailscape.core.Ride
import de.trailscape.core.RideStats
import de.trailscape.core.TrackPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Was der Hauptknopf des Tourdetails („Nochmal fahren") anbietet. */
class RideAgainOptionsTest {

    @Test
    fun `eine Aussenfahrt mit Spur bietet alle drei Arten in fester Reihenfolge`() {
        assertEquals(
            listOf(RideAgainOption.OUTDOOR, RideAgainOption.INDOOR, RideAgainOption.PREVIEW_3D),
            rideAgainOptions(indoor = false, pointCount = 120),
        )
    }

    @Test
    fun `eine Indoor-Tour laesst sich nur draussen nachfahren`() {
        assertEquals(
            listOf(RideAgainOption.OUTDOOR),
            rideAgainOptions(indoor = true, pointCount = 120),
        )
    }

    @Test
    fun `ohne Spur gibt es nichts nachzufahren`() {
        assertEquals(emptyList(), rideAgainOptions(indoor = false, pointCount = 0))
        assertEquals(emptyList(), rideAgainOptions(indoor = false, pointCount = 1))
        assertEquals(emptyList(), rideAgainOptions(indoor = true, pointCount = 1))
    }

    @Test
    fun `zwei Punkte genuegen`() {
        assertEquals(3, rideAgainOptions(indoor = false, pointCount = 2).size)
    }

    @Test
    fun `fehlende Wege des Aufrufers fallen weg`() {
        assertEquals(
            listOf(RideAgainOption.OUTDOOR, RideAgainOption.PREVIEW_3D),
            rideAgainOptions(indoor = false, pointCount = 50, indoorAvailable = false),
        )
        assertEquals(
            listOf(RideAgainOption.OUTDOOR, RideAgainOption.INDOOR),
            rideAgainOptions(indoor = false, pointCount = 50, previewAvailable = false),
        )
        assertEquals(
            listOf(RideAgainOption.OUTDOOR),
            rideAgainOptions(indoor = false, pointCount = 50, indoorAvailable = false, previewAvailable = false),
        )
    }

    @Test
    fun `direkter 1-Tipp-Indoor-Ghost-Einstieg gilt nur fuer gefahrene Aussenfahrten mit Zeitstempeln`() {
        val timedPoints = listOf(
            TrackPoint(lat = 48.5, lon = 9.1, time = 1_000L),
            TrackPoint(lat = 48.51, lon = 9.11, time = 2_000L),
        )
        val untimedPoints = listOf(
            TrackPoint(lat = 48.5, lon = 9.1, time = null),
            TrackPoint(lat = 48.51, lon = 9.11, time = null),
        )
        val outdoorRide = Ride(
            id = "out-1",
            name = "Hausrunde",
            createdAt = 1_000L,
            stats = RideStats(distanceKm = 20.0, ascentM = 200.0, descentM = 200.0),
            points = timedPoints,
        )
        assertTrue(canRideIndoorsAsGhost(outdoorRide, indoorAvailable = true))
        assertFalse(canRideIndoorsAsGhost(outdoorRide, indoorAvailable = false))
        assertFalse(canRideIndoorsAsGhost(outdoorRide.copy(planned = true), indoorAvailable = true))
        assertFalse(canRideIndoorsAsGhost(outdoorRide.copy(indoor = true), indoorAvailable = true))
        assertFalse(canRideIndoorsAsGhost(outdoorRide.copy(points = untimedPoints), indoorAvailable = true))
        assertFalse(canRideIndoorsAsGhost(outdoorRide.copy(points = timedPoints.take(1)), indoorAvailable = true))
    }
}

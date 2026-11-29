package de.trailscape.core

import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.indoor.WorkoutLibrary
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FitEncoderTest {

    @Test
    fun activityFitRoundTripsThroughParseFitWithValidCrc() {
        val start = 1_750_000_000_000L
        val pts = List(120) { i ->
            TrackPoint(
                lat = 50.9375 + i * 0.0001,
                lon = 6.9603 + i * 0.0001,
                ele = 55.0 + i * 0.5,
                time = start + i * 1000L,
                hr = 135 + (i % 20),
                power = 210 + (i % 40),
                cad = 88,
            )
        }
        val ride = Ride(
            id = "fit_test_1",
            name = "Abendrunde",
            createdAt = start,
            points = pts,
            stats = computeStats(pts),
            indoor = false,
        )

        val bytes = FitEncoder.encodeFitActivity(ride)
        assertTrue(bytes.size > 100)

        val parsed = parseFit(bytes, fallbackName = "Fallback", texts = CoreTextsDe)
        assertTrue(parsed.crcValid, "FIT-CRC muss gueltig sein")
        assertTrue(parsed.isCycling, "Sportart muss Cycling sein")
        assertEquals(pts.size, parsed.points.size)
        assertTrue(abs(parsed.points.first().lat - pts.first().lat) < 1e-5)
        assertTrue(abs(parsed.points.first().lon - pts.first().lon) < 1e-5)
        assertEquals(pts.first().hr, parsed.points.first().hr)
    }

    @Test
    fun activityFitRespectsPrivacyTrimOnOutdoorRides() {
        val start = 1_750_000_000_000L
        // 2 km Strecke (200 Punkte à ~10 m)
        val pts = List(200) { i ->
            TrackPoint(lat = 50.0 + i * 0.0001, lon = 7.0, ele = 100.0, time = start + i * 1000L, hr = 140)
        }
        val ride = Ride(
            id = "priv_1",
            name = "Heimrunde",
            createdAt = start,
            points = pts,
            stats = computeStats(pts),
            indoor = false,
        )
        val bytes = FitEncoder.encodeFitActivity(ride, privacyTrimMeters = 300.0)
        val parsed = parseFit(bytes, fallbackName = "Fallback", texts = CoreTextsDe)
        assertTrue(parsed.crcValid)
        assertTrue(parsed.points.size < pts.size - 20, "Start und Ziel muessen gekuerzt sein")
    }

    @Test
    fun courseAndWorkoutFitProduceValidFitHeadersAndCrc() {
        val pts = List(20) { i -> TrackPoint(lat = 50.0 + i * 0.001, lon = 7.0, ele = 120.0 + i) }
        val courseBytes = FitEncoder.encodeFitCourse("Koenigsforst Runde", pts)
        val parsedCourse = parseFit(courseBytes, fallbackName = "Kurs", texts = CoreTextsDe)
        assertTrue(parsedCourse.crcValid)
        assertEquals(20, parsedCourse.points.size)

        val workout = WorkoutLibrary.byId("sst_2x20")!!.toErgWorkout(german = true)
        val wktBytes = FitEncoder.encodeFitWorkout(workout, ftpW = 260.0)
        assertEquals('.'.code.toByte(), wktBytes[8])
        assertEquals('F'.code.toByte(), wktBytes[9])
        assertEquals('I'.code.toByte(), wktBytes[10])
        assertEquals('T'.code.toByte(), wktBytes[11])
        val computedCrc = FitEncoder.computeCrc(wktBytes, 0, wktBytes.size - 2)
        val storedCrc = (wktBytes[wktBytes.size - 2].toInt() and 0xFF) or ((wktBytes[wktBytes.size - 1].toInt() and 0xFF) shl 8)
        assertEquals(computedCrc, storedCrc, "Workout-FIT-CRC muss stimmen")
    }
}

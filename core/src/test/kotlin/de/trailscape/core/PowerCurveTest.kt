package de.trailscape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PowerCurveTest {

    private val nowMs: Long = 1_780_000_000_000L
    private val dayMs: Long = 86_400_000L

    private fun rideWithPower(
        id: String,
        daysAgo: Int,
        durationS: Int,
        planned: Boolean = false,
        powerAtSecond: (Int) -> Int?,
    ): Ride {
        val start = nowMs - daysAgo * dayMs
        val pts = List(durationS) { sec ->
            TrackPoint(
                lat = 48.4 + sec * 0.00001,
                lon = 9.05,
                ele = 450.0,
                time = start + sec * 1000L,
                power = powerAtSecond(sec),
            )
        }
        return Ride(
            id = id,
            name = "Ride $id",
            createdAt = start,
            stats = computeStats(pts).copy(durationS = durationS, movingTimeS = durationS),
            points = pts,
            planned = planned,
            powerMeasured = true,
        )
    }

    @Test
    fun ninetyDayCurveComputesAllKeyDurationsAndWattsPerKg() {
        // 65-minute ride with structured sprint, 1m, 5m, 20m, and steady base
        val ride = rideWithPower("r1", daysAgo = 5, durationS = 3900) { sec ->
            when {
                sec in 100 until 105 -> 900 // 5s sprint = 900W
                sec in 105 until 115 -> 700 // 15s avg = (5*900 + 10*700)/15 = 767W
                sec in 300 until 360 -> 450 // 1min = 450W
                sec in 600 until 900 -> 360 // 5min = 360W
                sec in 1200 until 2400 -> 300 // 20min = 300W
                else -> 210
            }
        }
        val summary = PowerCurve.ninetyDayCurve(
            rides = listOf(ride),
            riderMassKg = 75.0,
            nowMs = nowMs,
        )
        assertTrue(summary.hasData)
        assertEquals(1, summary.rideCount)
        assertEquals(90, summary.windowDays)
        assertFalse(summary.hasEstimatedFallback)
        assertEquals(listOf(5, 15, 60, 300, 1200, 3600), summary.points.map { it.durationS })

        assertEquals(900, summary.pointFor(5)?.watts)
        assertEquals(12.0, summary.pointFor(5)?.wattsPerKg)
        assertEquals(767, summary.pointFor(15)?.watts)
        assertEquals(450, summary.pointFor(60)?.watts)
        assertEquals(6.0, summary.pointFor(60)?.wattsPerKg)
        assertEquals(360, summary.pointFor(300)?.watts)
        assertEquals(300, summary.pointFor(1200)?.watts)
        assertEquals(4.0, summary.pointFor(1200)?.wattsPerKg)
        assertTrue((summary.pointFor(3600)?.watts ?: 0) > 210)
    }

    @Test
    fun excludesRidesOlderThan90DaysAndPlannedRides() {
        val oldRide = rideWithPower("old", daysAgo = 95, durationS = 1500) { 400 }
        val plannedRide = rideWithPower("plan", daysAgo = 2, durationS = 1500, planned = true) { 500 }
        val recentRide = rideWithPower("recent", daysAgo = 10, durationS = 1500) { 260 }

        val summary = PowerCurve.ninetyDayCurve(
            rides = listOf(oldRide, plannedRide, recentRide),
            riderMassKg = 70.0,
            nowMs = nowMs,
        )
        assertEquals(1, summary.rideCount)
        assertEquals(260, summary.pointFor(5)?.watts)
        assertEquals(260, summary.pointFor(1200)?.watts)
        assertEquals("recent", summary.pointFor(1200)?.rideId)
    }

    @Test
    fun gracefulFallbackUsesSummaryStatsWhenPerSecondSamplesAreMissing() {
        val summaryOnly = RidePowerSummary(
            rideId = "sum_60",
            createdAt = nowMs - 3 * dayMs,
            durationS = 4000,
            avgPowerW = 240.0,
            best20MinW = 285.0,
            maxPowerW = 810.0,
            measured = true,
        )
        val unmeasuredGpsEstimate = RidePowerSummary(
            rideId = "gps_only",
            createdAt = nowMs - 2 * dayMs,
            durationS = 4000,
            avgPowerW = 500.0,
            measured = false,
        )

        val result = PowerCurve.ninetyDayCurve(
            rides = emptyList(),
            summaryFallbacks = listOf(summaryOnly, unmeasuredGpsEstimate),
            riderMassKg = 75.0,
            nowMs = nowMs,
        )
        assertTrue(result.hasData)
        assertTrue(result.hasEstimatedFallback)
        assertEquals(1, result.rideCount)
        assertEquals(810, result.pointFor(5)?.watts)
        assertEquals(285, result.pointFor(1200)?.watts)
        assertEquals(240, result.pointFor(3600)?.watts)
        assertNull(result.pointFor(60), "60-min summary should not fabricate 1-min peak")
    }

    @Test
    fun sampleDataWinsOverLowerOrEqualSummaryFallbackForSameRide() {
        val sampleRide = rideWithPower("r_both", daysAgo = 1, durationS = 1250) { 300 }
        val fallbackSameId = RidePowerSummary(
            rideId = "r_both",
            createdAt = nowMs - dayMs,
            durationS = 1250,
            avgPowerW = 290.0,
            best20MinW = 295.0,
            measured = true,
        )
        val result = PowerCurve.ninetyDayCurve(
            rides = listOf(sampleRide),
            summaryFallbacks = listOf(fallbackSameId),
            riderMassKg = 75.0,
            nowMs = nowMs,
        )
        assertEquals(1, result.rideCount)
        assertFalse(result.hasEstimatedFallback)
        assertEquals(300, result.pointFor(1200)?.watts)
    }

    @Test
    fun phenotypeClassificationDistinguishesRiderProfilesAndRequiresEnoughData() {
        // Insufficient data (only 5s & 1min, missing 5min & 20min) -> null
        val shortOnly = listOf(
            PowerCurvePoint(5, 1100, 14.67),
            PowerCurvePoint(60, 500, 6.67),
        )
        assertNull(PowerCurve.classifyPhenotype(shortOnly, riderMassKg = 75.0))

        // Sprinter: dominant 5s relative to 20min
        val sprinter = listOf(
            PowerCurvePoint(5, 1150, 15.33),
            PowerCurvePoint(60, 520, 6.93),
            PowerCurvePoint(300, 340, 4.53),
            PowerCurvePoint(1200, 280, 3.73),
        )
        assertEquals(RiderPhenotype.SPRINTER, PowerCurve.classifyPhenotype(sprinter, 75.0))

        // Puncheur: high 1m/5m relative to 20m
        val puncheur = listOf(
            PowerCurvePoint(5, 860, 11.78),
            PowerCurvePoint(60, 540, 7.40),
            PowerCurvePoint(300, 385, 5.27),
            PowerCurvePoint(1200, 290, 3.97),
        )
        assertEquals(RiderPhenotype.PUNCHEUR, PowerCurve.classifyPhenotype(puncheur, 73.0))

        // Climber: high 20m W/kg (>= 4.0) with moderate sprint
        val climber = listOf(
            PowerCurvePoint(5, 650, 10.48),
            PowerCurvePoint(60, 400, 6.45),
            PowerCurvePoint(300, 320, 5.16),
            PowerCurvePoint(1200, 275, 4.44),
        )
        assertEquals(RiderPhenotype.CLIMBER, PowerCurve.classifyPhenotype(climber, 62.0))

        // Endurance: flat curve, strong 60m retention, lower W/kg
        val endurance = listOf(
            PowerCurvePoint(5, 600, 7.69),
            PowerCurvePoint(60, 360, 4.62),
            PowerCurvePoint(300, 290, 3.72),
            PowerCurvePoint(1200, 260, 3.33),
            PowerCurvePoint(3600, 232, 2.97),
        )
        assertEquals(RiderPhenotype.ENDURANCE, PowerCurve.classifyPhenotype(endurance, 78.0))

        // All-Rounder: balanced across durations
        val allRounder = listOf(
            PowerCurvePoint(5, 840, 11.20),
            PowerCurvePoint(60, 450, 6.00),
            PowerCurvePoint(300, 340, 4.53),
            PowerCurvePoint(1200, 285, 3.80),
        )
        assertEquals(RiderPhenotype.ALL_ROUNDER, PowerCurve.classifyPhenotype(allRounder, 75.0))
    }

    @Test
    fun handlesNullWeightGracefully() {
        val ride = rideWithPower("no_mass", daysAgo = 2, durationS = 120) { 300 }
        val result = PowerCurve.ninetyDayCurve(
            rides = listOf(ride),
            riderMassKg = null,
            nowMs = nowMs,
        )
        assertNotNull(result.pointFor(5))
        assertNull(result.pointFor(5)?.wattsPerKg)
        assertNull(result.phenotype)
    }
}

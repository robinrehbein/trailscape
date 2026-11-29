package de.trailscape.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StravaAnalyticsAndGearTest {

    @Test
    fun powerCurveAndPrDetectionWorkAccurately() {
        val start = 1_750_000_000_000L
        // 5 Minuten Fahrt: erste 60 s 320 W, restliche 240 s 200 W
        val pts1 = List(300) { i ->
            TrackPoint(50.0, 7.0, 100.0, time = start + i * 1000L, power = if (i < 60) 320 else 200)
        }
        val ride1 = Ride(id = "r1", name = "Fahrt 1", createdAt = start, stats = computeStats(pts1), points = pts1)
        val curve1 = PowerCurve.forRide(pts1, riderMassKg = 75.0, rideId = "r1")
        assertTrue(curve1.isNotEmpty())
        assertEquals(320, curve1.first { it.durationS == 5 }.watts)
        assertEquals(320, curve1.first { it.durationS == 60 }.watts)
        assertEquals(224, curve1.first { it.durationS == 300 }.watts) // (60*320 + 240*200)/300 = 224

        // Zweite Fahrt mit 350 W ueber 60 s -> neuer PR bei 5s, 15s, 30s, 60s
        val pts2 = List(300) { i ->
            TrackPoint(50.0, 7.0, 100.0, time = start + 86_400_000L + i * 1000L, power = if (i < 60) 350 else 190)
        }
        val ride2 = Ride(id = "r2", name = "Fahrt 2", createdAt = start + 86_400_000L, stats = computeStats(pts2), points = pts2)
        val prs = PowerCurve.newPrsForRide(ride2, listOf(ride1, ride2), riderMassKg = 75.0)
        assertTrue(prs.any { it.durationS == 60 && it.watts == 350 })
    }

    @Test
    fun powerAndHrZoneDistributionsSumTo100Percent() {
        val start = 1_750_000_000_000L
        val pts = List(100) { i ->
            TrackPoint(
                lat = 50.0,
                lon = 7.0,
                time = start + i * 1000L,
                power = if (i < 50) 160 else 250, // bei FTP 250: 50s Z2 (64%), 50s Z4 (100%)
                hr = if (i < 50) 130 else 165,    // bei HFmax 190: Z2 & Z4
            )
        }
        val pZones = RideZoneSummary.powerZones(pts, ftpW = 250.0)
        assertEquals(7, pZones.size)
        assertEquals(50, pZones[1].seconds) // Z2
        assertEquals(50, pZones[3].seconds) // Z4

        val hrZones = RideZoneSummary.hrZones(pts, maxHrBpm = 190)
        assertEquals(5, hrZones.size)
        assertEquals(100, hrZones.sumOf { it.seconds })
    }

    @Test
    fun yearlyRecapAggregatesIndoorAndOutdoorCorrectly() {
        val t2026 = 1_772_323_200_000L // 2026-03-01T00:00:00Z
        val rOut = Ride(id = "a", name = "Draussen", createdAt = t2026, stats = RideStats(distanceKm = 80.0, ascentM = 950.0, descentM = 950.0, movingTimeS = 10800), points = emptyList(), indoor = false)
        val rIn = Ride(id = "b", name = "Drinnen", createdAt = t2026 + 86_400_000L, stats = RideStats(distanceKm = 35.0, ascentM = 400.0, descentM = 400.0, movingTimeS = 3600), points = emptyList(), indoor = true)
        val recap = YearlyRecap.compute(listOf(rOut, rIn), year = 2026, zoneId = ZoneOffset.UTC)
        assertEquals(2, recap.totalRides)
        assertEquals(1, recap.indoorRides)
        assertEquals(1, recap.outdoorRides)
        assertEquals(115.0, recap.totalKm, 0.01)
        assertEquals(1350.0, recap.totalAscentM, 0.01)
        assertEquals(80.0, recap.longestRideKm, 0.01)
        assertEquals(2, recap.activeDays)
        assertEquals(115.0, recap.monthlyKm[2], 0.01) // Maerz = Index 2
    }

    @Test
    fun gearTrackingComputesMileageWearAndRoundTripsJson() {
        val bike = BikeGear(
            id = "gravel_1",
            name = "Canyon Grail",
            type = BikeType.GRAVEL,
            weightKg = 8.9,
            initialKm = 2600.0,
            isDefaultOutdoor = true,
            components = listOf(BikeComponent("c1", ComponentKind.CHAIN, "Kette", installedAtBikeKm = 0.0, serviceIntervalKm = 3000.0)),
        )
        val ride = Ride(id = "r1", name = "Tour", createdAt = 1_750_000_000_000L, stats = RideStats(distanceKm = 150.0, ascentM = 1200.0, descentM = 1200.0), points = emptyList(), indoor = false)
        val total = GearTracking.totalKmForBike(bike, listOf(ride))
        assertEquals(2750.0, total, 0.01)
        assertTrue(bike.components.first().needsService(total), "2750 / 3000 km = 92% -> Wartung faellig")

        val json = GearTracking.encodeBikes(listOf(bike))
        val decoded = GearTracking.decodeBikes(json)
        assertEquals(1, decoded.size)
        assertEquals("Canyon Grail", decoded.first().name)
        assertEquals(1, decoded.first().components.size)
    }
}

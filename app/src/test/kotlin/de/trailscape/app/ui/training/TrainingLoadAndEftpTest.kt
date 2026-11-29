package de.trailscape.app.ui.training

import de.trailscape.app.ui.computeInsights
import de.trailscape.core.InMemoryRideLoadFactsStore
import de.trailscape.core.Ride
import de.trailscape.core.RideStats
import de.trailscape.core.TrackPoint
import de.trailscape.core.TrainingProfile
import de.trailscape.core.computeStats
import de.trailscape.core.i18n.CoreTextsDe
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pure-JVM unit tests for [TrainingLoadAndEftp]: automatic eFTP estimation,
 * combined Indoor + Outdoor training load & form classification, and integration
 * with [computeInsights].
 */
class TrainingLoadAndEftpTest {

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val now: LocalDateTime = LocalDateTime.of(2026, 6, 15, 12, 0)
    private val nowMs: Long = epochMs(now)
    private val profile = TrainingProfile(ageYears = 40, weightKg = 75.0)

    private fun epochMs(at: LocalDateTime): Long =
        at.atZone(zone).toInstant().toEpochMilli()

    private fun powerRide(
        id: String,
        startedAt: LocalDateTime,
        durationSeconds: Int,
        powerAtSecond: (Int) -> Int?,
        stepSeconds: Int = 5,
        indoor: Boolean = false,
        planned: Boolean = false,
        stationary: Boolean = false,
        hr: Int? = 145,
        distanceKmOverride: Double? = null,
    ): Ride {
        val startMs = epochMs(startedAt)
        val count = durationSeconds / stepSeconds
        val stepDeg = if (stationary) 0.0 else 8.0 * stepSeconds / 111_320.0
        val points = (0..count).map { idx ->
            val sec = idx * stepSeconds
            TrackPoint(
                lat = 48.4 + idx * stepDeg,
                lon = 9.1,
                ele = 450.0,
                time = startMs + sec * 1000L,
                hr = hr,
                power = powerAtSecond(sec),
            )
        }
        val computed = computeStats(points)
        val stats = if (distanceKmOverride != null) {
            computed.copy(
                distanceKm = distanceKmOverride,
                durationS = durationSeconds,
                movingTimeS = durationSeconds,
            )
        } else if (stationary) {
            computed.copy(
                distanceKm = 0.0,
                durationS = durationSeconds,
                movingTimeS = durationSeconds,
            )
        } else {
            computed
        }
        return Ride(
            id = id,
            name = "Ride $id",
            createdAt = startMs,
            stats = stats,
            points = points,
            planned = planned,
            indoor = indoor,
        )
    }

    private fun hrRide(
        id: String,
        startedAt: LocalDateTime,
        durationSeconds: Int = 3600,
        hr: Int = 140,
        distanceKm: Double = 28.0,
        indoor: Boolean = false,
        planned: Boolean = false,
    ): Ride {
        val startMs = epochMs(startedAt)
        val speedMs = distanceKm * 1000.0 / durationSeconds
        val stepDeg = speedMs * 5.0 / 111_320.0
        val steps = durationSeconds / 5
        val points = (0..steps).map { idx ->
            TrackPoint(
                lat = 48.0 + idx * stepDeg,
                lon = 11.0,
                ele = 500.0,
                time = startMs + idx * 5_000L,
                hr = hr,
                power = null,
            )
        }
        return Ride(
            id = id,
            name = "Ride $id",
            createdAt = startMs,
            stats = RideStats(
                distanceKm = distanceKm,
                ascentM = 200.0,
                descentM = 200.0,
                durationS = durationSeconds,
                movingTimeS = durationSeconds,
                avgSpeedKmh = distanceKm / (durationSeconds / 3600.0),
                avgHrBpm = hr,
                maxHrBpm = hr + 12,
            ),
            points = points,
            planned = planned,
            indoor = indoor,
        )
    }

    // -----------------------------------------------------------------------
    // Empty history & filtering
    // -----------------------------------------------------------------------

    @Test
    fun `empty ride history returns null eFTP and BUILDING load summary`() {
        assertNull(estimateEftp(emptyList(), currentFtpW = 240, nowMs = nowMs))

        val summary = computeTrainingLoadSummary(emptyList(), profile, nowMs = nowMs, zoneId = zone)
        assertEquals(TrainingFormState.BUILDING, summary.formState)
        assertEquals(0.0, summary.acuteLoad7d)
        assertEquals(0.0, summary.chronicWeeklyLoad28d)
        assertNull(summary.loadRatio)
        assertFalse(summary.hasData)
        assertEquals(0.0, summary.indoorKm28d)
        assertEquals(0.0, summary.outdoorKm28d)
        assertEquals(0, summary.indoorMinutes28d)
        assertEquals(0, summary.outdoorMinutes28d)
        assertEquals(0.0, summary.indoorShare28d)
    }

    @Test
    fun `planned rides are ignored and non-power rides do not produce eFTP`() {
        val plannedPower = powerRide("p", now.minusDays(1), 2400, { 340 }, planned = true)
        val hrOnly = hrRide("hr", now.minusDays(2), durationSeconds = 3600, hr = 145)

        assertNull(estimateEftp(listOf(plannedPower, hrOnly), nowMs = nowMs))

        val summary = computeTrainingLoadSummary(listOf(plannedPower, hrOnly), profile, nowMs = nowMs, zoneId = zone)
        assertEquals(1, summary.outdoorRides7d)
        assertEquals(1, summary.totalRides28d)
        assertEquals(28.0, summary.outdoorKm7d, 1e-6)
    }

    @Test
    fun `rides shorter than 20 min or older than 90 days do not qualify for eFTP`() {
        val tooShort = powerRide("short", now.minusDays(2), durationSeconds = 19 * 60, powerAtSecond = { 320 }, stepSeconds = 1)
        val tooOld = powerRide("old", now.minusDays(91), durationSeconds = 40 * 60, powerAtSecond = { 320 })
        val lowNoise = powerRide("low", now.minusDays(3), durationSeconds = 30 * 60, powerAtSecond = { 30 })

        assertNull(estimateEftp(listOf(tooShort, tooOld, lowNoise), nowMs = nowMs))
    }

    @Test
    fun `two 10-min efforts separated by a 15-min pause do not merge into a 20-min eFTP`() {
        val startMs = epochMs(now.minusDays(2))
        val firstBlock = (0 until 610).map { s ->
            TrackPoint(lat = 48.0, lon = 9.0, time = startMs + s * 1000L, power = 340)
        }
        // 15-minute pause gap (900 s > maxSegmentDtS) even though total power duration > 20 min
        val secondBlock = (0 until 610).map { s ->
            TrackPoint(lat = 48.0, lon = 9.0, time = startMs + (610 + 900 + s) * 1000L, power = 340)
        }
        val pausedRide = Ride(
            id = "paused",
            name = "Paused",
            createdAt = startMs,
            stats = RideStats(distanceKm = 15.0, ascentM = 0.0, descentM = 0.0, durationS = 2120, movingTimeS = 1220),
            points = firstBlock + secondBlock,
            indoor = true,
        )

        assertNull(estimateEftp(listOf(pausedRide), nowMs = nowMs))
    }

    // -----------------------------------------------------------------------
    // Auto eFTP Estimation
    // -----------------------------------------------------------------------

    @Test
    fun `20-min outdoor and indoor power rides estimate 0_95 x peak 20m and pick highest`() {
        // Ride 1 (15 days ago, outdoor): 40 min with 20 min @ 280 W -> 266 W
        val r1 = powerRide(
            id = "out1",
            startedAt = now.minusDays(15),
            durationSeconds = 40 * 60,
            powerAtSecond = { sec -> if (sec < 20 * 60) 280 else 180 },
            indoor = false,
        )
        // Ride 2 (3 days ago, indoor, 1s sampling): exactly 20 min @ 300 W -> 285 W
        val r2 = powerRide(
            id = "in2",
            startedAt = now.minusDays(3),
            durationSeconds = 20 * 60,
            stepSeconds = 1,
            powerAtSecond = { 300 },
            indoor = true,
        )
        // Ride 3 (1 day ago, indoor recovery): 30 min @ 160 W -> 152 W (does not pull down eFTP)
        val r3 = powerRide(
            id = "in3",
            startedAt = now.minusDays(1),
            durationSeconds = 30 * 60,
            powerAtSecond = { 160 },
            indoor = true,
        )

        val estimate = assertNotNull(estimateEftp(listOf(r1, r2, r3), currentFtpW = 260, nowMs = nowMs))
        assertEquals(285, estimate.watts)
        assertEquals(25, estimate.deltaFromCurrentFtp)
        assertEquals(3, estimate.basedOnRides)
        assertEquals(epochMs(now.minusDays(3)), estimate.sourceDateMs)
        assertTrue(estimate.shouldOfferApply)
    }

    @Test
    fun `exact 1200 1-second samples starting at t=0 qualify as a 20-minute effort`() {
        val startMs = epochMs(now.minusDays(1))
        val points = List(1200) { s ->
            TrackPoint(lat = 48.0, lon = 9.0, time = startMs + s * 1000L, power = 280)
        }
        val ride = Ride(
            id = "exact-1200",
            name = "20m Test",
            createdAt = startMs,
            stats = RideStats(distanceKm = 12.0, ascentM = 0.0, descentM = 0.0, durationS = 1200, movingTimeS = 1200),
            points = points,
            indoor = true,
        )
        val estimate = assertNotNull(estimateEftp(listOf(ride), nowMs = nowMs))
        assertEquals(266, estimate.watts) // 0.95 * 280
    }

    @Test
    fun `duration-adjusted curve estimates full 60-min steady power instead of penalizing at 0_95`() {
        val steadyHour = powerRide(
            id = "tt60",
            startedAt = now.minusDays(5),
            durationSeconds = 60 * 60,
            powerAtSecond = { 260 },
            indoor = true,
        )

        val estimate = assertNotNull(estimateEftp(listOf(steadyHour), currentFtpW = 250, nowMs = nowMs))
        assertEquals(260, estimate.watts)
        assertEquals(10, estimate.deltaFromCurrentFtp)
    }

    @Test
    fun `stationary indoor ride with zero GPS distance qualifies for eFTP and load`() {
        val stationary = powerRide(
            id = "stat",
            startedAt = now.minusDays(2),
            durationSeconds = 30 * 60,
            powerAtSecond = { 240 },
            indoor = true,
            stationary = true,
            hr = null,
            distanceKmOverride = 14.0,
        )

        val estimate = assertNotNull(estimateEftp(listOf(stationary), nowMs = nowMs))
        assertEquals(233, estimate.watts) // 0.97 * 240 (30m steady)
        assertNull(estimate.deltaFromCurrentFtp)
        assertTrue(estimate.shouldOfferApply)

        val summary = computeTrainingLoadSummary(listOf(stationary), profile, nowMs = nowMs, zoneId = zone)
        assertTrue(summary.indoorLoad7d > 0.0)
        assertEquals(14.0, summary.indoorKm7d, 1e-6)
        assertEquals(30, summary.indoorMinutes7d)

        // Zero distance and movingTimeS == 0 from `computeStats` still falls back to `durationS`
        val zeroDistRide = stationary.copy(
            stats = RideStats(distanceKm = 0.0, ascentM = 0.0, descentM = 0.0, durationS = 30 * 60, movingTimeS = 0),
        )
        val zeroSummary = computeTrainingLoadSummary(listOf(zeroDistRide), profile, nowMs = nowMs, zoneId = zone)
        assertTrue(zeroSummary.indoorLoad7d > 0.0)
        assertEquals(30, zeroSummary.indoorMinutes7d)
        assertEquals(1.0, zeroSummary.indoorShare28d, 1e-6)
    }

    @Test
    fun `apply threshold requires abs delta at least 5 W when configured FTP exists`() {
        val ride = powerRide("r", now.minusDays(1), 25 * 60, { 300 }) // eFTP = 285 W

        val noCurrent = assertNotNull(estimateEftp(listOf(ride), currentFtpW = null, nowMs = nowMs))
        assertNull(noCurrent.deltaFromCurrentFtp)
        assertTrue(noCurrent.shouldOfferApply)

        val plus5 = assertNotNull(estimateEftp(listOf(ride), currentFtpW = 280, nowMs = nowMs))
        assertEquals(5, plus5.deltaFromCurrentFtp)
        assertTrue(plus5.shouldOfferApply)

        val minus5 = assertNotNull(estimateEftp(listOf(ride), currentFtpW = 290, nowMs = nowMs))
        assertEquals(-5, minus5.deltaFromCurrentFtp)
        assertTrue(minus5.shouldOfferApply)

        val plus4 = assertNotNull(estimateEftp(listOf(ride), currentFtpW = 281, nowMs = nowMs))
        assertEquals(4, plus4.deltaFromCurrentFtp)
        assertFalse(plus4.shouldOfferApply)

        val minus4 = assertNotNull(estimateEftp(listOf(ride), currentFtpW = 289, nowMs = nowMs))
        assertEquals(-4, minus4.deltaFromCurrentFtp)
        assertFalse(minus4.shouldOfferApply)

        val exact = assertNotNull(estimateEftp(listOf(ride), currentFtpW = 285, nowMs = nowMs))
        assertEquals(0, exact.deltaFromCurrentFtp)
        assertFalse(exact.shouldOfferApply)
    }

    // -----------------------------------------------------------------------
    // Combined Indoor + Outdoor Load & Form states
    // -----------------------------------------------------------------------

    @Test
    fun `short history under 14 days classifies as BUILDING with null ratio`() {
        val rides = listOf(
            hrRide("r1", now.minusDays(5), durationSeconds = 5400, hr = 155, distanceKm = 45.0, indoor = false),
            hrRide("r2", now.minusDays(1), durationSeconds = 3600, hr = 160, distanceKm = 30.0, indoor = true),
        )

        val summary = computeTrainingLoadSummary(rides, profile, nowMs = nowMs, zoneId = zone)
        assertEquals(TrainingFormState.BUILDING, summary.formState)
        assertNull(summary.loadRatio)
        assertTrue(summary.historyDays < MIN_HISTORY_DAYS_FOR_FORM)
        assertTrue(summary.acuteLoad7d > 0.0)
        assertTrue(summary.chronicWeeklyLoad28d > 0.0)
    }

    @Test
    fun `steady indoor and outdoor training over 4 weeks classifies as PRODUCTIVE`() {
        val rides = listOf(
            hrRide("w4-out", now.minusDays(25), durationSeconds = 5400, hr = 148, distanceKm = 42.0, indoor = false),
            hrRide("w4-in", now.minusDays(22), durationSeconds = 3600, hr = 148, distanceKm = 28.0, indoor = true),
            hrRide("w3-out", now.minusDays(18), durationSeconds = 5400, hr = 148, distanceKm = 42.0, indoor = false),
            hrRide("w3-in", now.minusDays(15), durationSeconds = 3600, hr = 148, distanceKm = 28.0, indoor = true),
            hrRide("w2-out", now.minusDays(11), durationSeconds = 5400, hr = 148, distanceKm = 42.0, indoor = false),
            hrRide("w2-in", now.minusDays(8), durationSeconds = 3600, hr = 148, distanceKm = 28.0, indoor = true),
            hrRide("w1-out", now.minusDays(4), durationSeconds = 5400, hr = 148, distanceKm = 42.0, indoor = false),
            hrRide("w1-in", now.minusDays(1), durationSeconds = 3600, hr = 148, distanceKm = 28.0, indoor = true),
        )

        val summary = computeTrainingLoadSummary(rides, profile, nowMs = nowMs, zoneId = zone)
        assertEquals(TrainingFormState.PRODUCTIVE, summary.formState)
        val ratio = assertNotNull(summary.loadRatio)
        assertEquals(1.0, ratio, 0.05)

        // Verify exact Indoor vs Outdoor km & minutes splits
        assertEquals(168.0, summary.outdoorKm28d, 1e-6)
        assertEquals(112.0, summary.indoorKm28d, 1e-6)
        assertEquals(360, summary.outdoorMinutes28d)
        assertEquals(240, summary.indoorMinutes28d)
        assertEquals(4, summary.outdoorRides28d)
        assertEquals(4, summary.indoorRides28d)
        assertEquals(42.0, summary.outdoorKm7d, 1e-6)
        assertEquals(28.0, summary.indoorKm7d, 1e-6)
        assertEquals(90, summary.outdoorMinutes7d)
        assertEquals(60, summary.indoorMinutes7d)
        assertEquals(112.0 / 280.0, summary.indoorShare28d, 1e-6)
    }

    @Test
    fun `taper week after consistent baseline classifies as FRESH`() {
        val rides = listOf(
            hrRide("w4", now.minusDays(25), durationSeconds = 7200, hr = 155, distanceKm = 60.0, indoor = false),
            hrRide("w3", now.minusDays(18), durationSeconds = 7200, hr = 155, distanceKm = 60.0, indoor = false),
            hrRide("w2", now.minusDays(11), durationSeconds = 7200, hr = 155, distanceKm = 60.0, indoor = true),
            // Taper week: one short easy spin
            hrRide("w1", now.minusDays(2), durationSeconds = 1800, hr = 120, distanceKm = 12.0, indoor = true),
        )

        val summary = computeTrainingLoadSummary(rides, profile, nowMs = nowMs, zoneId = zone)
        assertEquals(TrainingFormState.FRESH, summary.formState)
        val ratio = assertNotNull(summary.loadRatio)
        assertTrue(ratio < 0.8, "Expected ratio < 0.8, was $ratio")
    }

    @Test
    fun `sudden acute load jump over light baseline classifies as HIGH_LOAD`() {
        val rides = listOf(
            hrRide("w4", now.minusDays(25), durationSeconds = 2700, hr = 135, distanceKm = 20.0, indoor = false),
            hrRide("w3", now.minusDays(18), durationSeconds = 2700, hr = 135, distanceKm = 20.0, indoor = true),
            hrRide("w2", now.minusDays(11), durationSeconds = 2700, hr = 135, distanceKm = 20.0, indoor = false),
            // Sudden high-volume week (both indoor and outdoor hard rides)
            hrRide("w1-a", now.minusDays(5), durationSeconds = 7200, hr = 165, distanceKm = 65.0, indoor = false),
            hrRide("w1-b", now.minusDays(3), durationSeconds = 5400, hr = 165, distanceKm = 45.0, indoor = true),
            hrRide("w1-c", now.minusDays(1), durationSeconds = 5400, hr = 165, distanceKm = 45.0, indoor = false),
        )

        val summary = computeTrainingLoadSummary(rides, profile, nowMs = nowMs, zoneId = zone)
        assertEquals(TrainingFormState.HIGH_LOAD, summary.formState)
        val ratio = assertNotNull(summary.loadRatio)
        assertTrue(ratio > 1.5, "Expected ratio > 1.5, was $ratio")
    }

    @Test
    fun `rides older than 28 days affect historyDays only and not 28d volume splits`() {
        val oldRide = hrRide("old", now.minusDays(45), durationSeconds = 3600, hr = 150, distanceKm = 35.0, indoor = false)
        val recentIndoor = hrRide("in", now.minusDays(3), durationSeconds = 3600, hr = 150, distanceKm = 30.0, indoor = true)
        val recentOutdoor = hrRide("out", now.minusDays(10), durationSeconds = 3600, hr = 150, distanceKm = 32.0, indoor = false)

        val summary = computeTrainingLoadSummary(
            listOf(oldRide, recentIndoor, recentOutdoor),
            profile,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(46, summary.historyDays)
        assertEquals(30.0, summary.indoorKm28d, 1e-6)
        assertEquals(32.0, summary.outdoorKm28d, 1e-6)
        assertEquals(1, summary.indoorRides28d)
        assertEquals(1, summary.outdoorRides28d)
        assertEquals(1, summary.indoorRides7d)
        assertEquals(0, summary.outdoorRides7d)
    }

    @Test
    fun `7-day and 28-day window boundaries and form ratio thresholds match specification`() {
        assertEquals(TrainingFormState.BUILDING, classifyTrainingForm(100.0, 100.0, historyDays = 13))
        assertEquals(TrainingFormState.BUILDING, classifyTrainingForm(15.0, 19.9, historyDays = 28))
        assertEquals(TrainingFormState.FRESH, classifyTrainingForm(79.0, 100.0, historyDays = 14))
        assertEquals(TrainingFormState.PRODUCTIVE, classifyTrainingForm(80.0, 100.0, historyDays = 14))
        assertEquals(TrainingFormState.PRODUCTIVE, classifyTrainingForm(150.0, 100.0, historyDays = 28))
        assertEquals(TrainingFormState.HIGH_LOAD, classifyTrainingForm(151.0, 100.0, historyDays = 28))

        val day6In = hrRide("d6", now.minusDays(6), distanceKm = 10.0, indoor = true)
        val day7Out = hrRide("d7", now.minusDays(7), distanceKm = 20.0, indoor = false)
        val day27In = hrRide("d27", now.minusDays(27), distanceKm = 30.0, indoor = true)
        val day28Out = hrRide("d28", now.minusDays(28), distanceKm = 40.0, indoor = false)
        val summary = computeTrainingLoadSummary(
            listOf(day6In, day7Out, day27In, day28Out),
            profile,
            nowMs = nowMs,
            zoneId = zone,
        )
        assertEquals(10.0, summary.indoorKm7d, 1e-6)
        assertEquals(0.0, summary.outdoorKm7d, 1e-6)
        assertEquals(40.0, summary.indoorKm28d, 1e-6)
        assertEquals(20.0, summary.outdoorKm28d, 1e-6)
        assertEquals(29, summary.historyDays)
    }

    // -----------------------------------------------------------------------
    // TrainingInsights integration
    // -----------------------------------------------------------------------

    @Test
    fun `computeInsights populates autoEftp without overwriting configured FTP and exposes loadSummary`() {
        val measuredIndoor = powerRide(
            id = "m-in",
            startedAt = now.minusDays(2),
            durationSeconds = 30 * 60,
            powerAtSecond = { 300 },
            indoor = true,
        )
        val baselineOutdoor = hrRide(
            id = "b-out",
            startedAt = now.minusDays(20),
            durationSeconds = 3600,
            hr = 150,
            distanceKm = 30.0,
            indoor = false,
        )
        val allRides = listOf(measuredIndoor, baselineOutdoor)
        val configuredProfile = profile.copyWith(eftpOverrideW = 250.0)

        val insights = computeInsights(
            rides = allRides.map { it.toSummary() },
            vitals = null,
            profile = configuredProfile,
            now = now,
            factsStore = InMemoryRideLoadFactsStore(),
            loadRide = { id -> allRides.firstOrNull { it.id == id } },
            texts = CoreTextsDe,
        )

        // Configured FTP in profile stays untouched at 250 W.
        assertEquals(250.0, insights.profile.eftpOverrideW)
        assertEquals(250.0, insights.eftp.watts, 1e-9)

        // Auto eFTP detects 285 W (+35 W delta) from the measured power ride.
        val auto = assertNotNull(insights.autoEftp)
        assertEquals(285, auto.watts)
        assertEquals(35, auto.deltaFromCurrentFtp)
        assertEquals(1, auto.basedOnRides)
        assertTrue(auto.shouldOfferApply)

        // Combined load summary splits indoor and outdoor cleanly.
        assertTrue(insights.loadSummary.hasData)
        assertEquals(1, insights.loadSummary.indoorRides28d)
        assertEquals(1, insights.loadSummary.outdoorRides28d)
        assertEquals(30, insights.loadSummary.indoorMinutes28d)
        assertEquals(60, insights.loadSummary.outdoorMinutes28d)
    }

    @Test
    fun `computeInsights keeps autoEftp null when rides only use GPS physics estimation`() {
        val gpsOnly = hrRide("gps", now.minusDays(3), durationSeconds = 3600, hr = 140, distanceKm = 30.0)
        val insights = computeInsights(
            rides = listOf(gpsOnly.toSummary()),
            vitals = null,
            profile = profile,
            now = now,
            factsStore = InMemoryRideLoadFactsStore(),
            loadRide = { gpsOnly },
            texts = CoreTextsDe,
        )

        assertNull(insights.autoEftp)
    }
}

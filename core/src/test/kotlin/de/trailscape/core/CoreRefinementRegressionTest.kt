package de.trailscape.core

import de.trailscape.core.i18n.CoreTextsDe
import de.trailscape.core.indoor.PowerMeterTrainer
import de.trailscape.core.indoor.RiderSetup
import de.trailscape.core.indoor.TrainerCapabilities
import de.trailscape.core.indoor.TrainerCommand
import de.trailscape.core.indoor.TrainerConnection
import de.trailscape.core.indoor.TrainerListener
import de.trailscape.core.indoor.TrainerTelemetry
import de.trailscape.core.indoor.WorkoutCodec
import de.trailscape.core.indoor.advancePhysics
import de.trailscape.core.indoor.steadySpeedMps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreRefinementRegressionTest {

    @Test
    fun privacyTrimNeverFallsBackToUntrimmedHomePointsOnShortRide() {
        val shortRide = Ride(
            id = "short_home",
            name = "Kurzrunde",
            createdAt = 1_765_000_000_000L,
            stats = RideStats(distanceKm = 0.2, ascentM = 2.0, descentM = 2.0, durationS = 60, movingTimeS = 60),
            points = listOf(
                TrackPoint(lat = 48.1370, lon = 11.5750, ele = 520.0, time = 1_765_000_000_000L),
                TrackPoint(lat = 48.1375, lon = 11.5755, ele = 521.0, time = 1_765_000_030_000L),
                TrackPoint(lat = 48.1380, lon = 11.5760, ele = 522.0, time = 1_765_000_060_000L),
            ),
            planned = false,
            indoor = false,
        )

        val gpx = rideToGpx(shortRide, privacyTrimMeters = 500.0)
        assertFalse(gpx.contains("<trkpt"), "GPX with privacy trim must not leak untrimmed home coordinates")

        val fit = FitEncoder.encodeFitActivity(shortRide, privacyTrimMeters = 500.0)
        assertTrue(fit.isNotEmpty(), "FIT file must still encode cleanly even when all points are trimmed")
        val parsed = runCatching { parseFit(fit, null, CoreTextsDe) }.getOrNull()
        assertTrue(parsed == null || parsed.points.isEmpty(), "FIT with privacy trim must not leak untrimmed home points")
    }

    @Test
    fun workoutCodecIgnoresXmlCommentsAndSupportsSingleQuotedAttributes() {
        val zwo = """
            <workout_file>
                <name>Test Single Quotes</name>
                <workout>
                    <!-- <SteadyState Duration="999" Power="1.5"/> -->
                    <Warmup Duration='300' PowerLow='0.50' PowerHigh='0.75'/>
                    <SteadyState Duration='600' Power='0.88'/>
                </workout>
            </workout_file>
        """.trimIndent()
        val parsed = WorkoutCodec.parseZwo(zwo)
        assertEquals("Test Single Quotes", parsed.nameDe)
        assertEquals(900, parsed.steps.sumOf { it.durationS })
    }

    @Test
    fun powerMeterTrainerResetsStaleCadenceOnTimeoutAndGuardsNaN() {
        val trainer = PowerMeterTrainer()
        val received = mutableListOf<TrainerTelemetry>()
        trainer.start(
            object : TrainerListener {
                override fun onConnection(state: TrainerConnection, capabilities: TrainerCapabilities) = Unit
                override fun onTelemetry(telemetry: TrainerTelemetry) {
                    received += telemetry
                }
                override fun onCommandFailed(command: TrainerCommand, reason: String) = Unit
            },
        )
        trainer.pushMeasurement(nowMs = 1_000L, powerW = 220.0, cadenceRpm = 88.0)
        trainer.pushMeasurement(nowMs = 1_500L, powerW = Double.NaN, cadenceRpm = Double.NaN)
        assertEquals(220, received.last().powerW)
        assertEquals(88.0, received.last().cadenceRpm)

        // After 3s timeout, both power and cadence must drop to 0
        trainer.tick(nowMs = 5_000L)
        assertEquals(0, received.last().powerW)
        assertEquals(0.0, received.last().cadenceRpm)

        // Next packet with null cadence must NOT resurrect stale 88 rpm
        trainer.pushMeasurement(nowMs = 5_500L, powerW = 0.0, cadenceRpm = null)
        assertEquals(0.0, received.last().cadenceRpm)
    }

    @Test
    fun nanGuardsPreventCrashesInNavigationTurnHintsGearAndPhysics() {
        assertNull(ansageAbstandM(Double.NaN))
        assertNull(ansageAbstandM(Double.POSITIVE_INFINITY))

        val comp = BikeComponent("c1", ComponentKind.CHAIN, "Chain", installedAtBikeKm = Double.NaN)
        assertEquals(0, comp.wearPercent(Double.NaN))

        val nav = RouteNavigator(
            listOf(
                TrackPoint(48.0, 11.0),
                TrackPoint(48.01, 11.01),
            ),
        )
        val nanState = nav.update(Double.NaN, Double.NaN, now = 1_000L)
        assertFalse(nanState.offRoute)

        val reroute = RerouteController()
        assertFalse(
            reroute.shouldReroute(
                NavState(
                    nearestIndex = 0,
                    distanceToRouteM = Double.NaN,
                    doneKm = 0.0,
                    remainingKm = 1.0,
                    offRoute = true,
                ),
                nowMs = 10_000L,
                inFlight = false,
            ),
        )

        val rider = RiderSetup(
            riderMassKg = 75.0,
            bikeMassKg = 8.0,
            cdaM2 = 0.32,
            profileCrr = 0.005,
            ftpW = 220.0,
        )
        val phys = advancePhysics(
            speedMps = 8.0,
            powerW = 200.0,
            gradePct = 0.0,
            crr = 0.005,
            eleM = 500.0,
            headwindMps = 0.0,
            rider = rider,
            dtS = 1_000_000.0, // Huge clock jump must not freeze
        )
        assertTrue(phys.speedMps.isFinite())
        assertTrue(steadySpeedMps(Double.NaN, Double.NaN, Double.NaN, 500.0, Double.NaN, rider).isFinite())
    }

    @Test
    fun gpxExportSkipsNonFiniteCoordinatesAndElevations() {
        val xml = buildGpx(
            name = "Finite Check",
            points = listOf(
                TrackPoint(Double.NaN, 11.0, ele = 500.0),
                TrackPoint(48.1, 11.5, ele = Double.NaN),
            ),
        )
        assertFalse(xml.contains("NaN"))
        assertTrue(xml.contains("lat=\"48.1\""))
    }
}

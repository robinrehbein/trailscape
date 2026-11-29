package de.trailscape.core.indoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PacerAndDraftingTest {

    private fun flatRoute(lengthM: Double = 5000.0): IndoorRoute {
        val pts = List(101) { i ->
            val d = i * (lengthM / 100.0)
            IndoorRoutePoint(
                distM = d,
                lat = 50.0 + d / 111_000.0,
                lon = 7.0,
                eleM = 100.0,
            )
        }
        return IndoorRoute(
            id = "flat",
            name = "Flat Test",
            points = pts,
            surfaces = listOf(SurfaceSection(0.0, lengthM, SurfaceKind.ASPHALT)),
            source = IndoorRouteSource.NONE,
            isLoop = true,
        )
    }

    @Test
    fun pacerAdvancesAndProducesDraftWhenRiderIsBehind() {
        val route = flatRoute()
        val sim = PacerSimulation(PacerTier.TEMPO, route)
        var state = sim.step(0.0, riderDistM = 0.0, riderSpeedMps = 0.0)
        assertTrue(state.pacerDistM > 0.0)

        // Simuliere 20 Sekunden, Fahrer faehrt 2 m hinter dem Pacer bei 10 m/s
        for (i in 1..200) {
            state = sim.step(0.1, riderDistM = state.pacerDistM - 2.2, riderSpeedMps = 10.0)
        }
        assertTrue(state.pacerSpeedMps > 6.0, "Pacer faehrt realistisches Tempo: ${state.pacerSpeedMps}")
        assertTrue(state.draftFactor < 0.90, "Windschatten greift hinter dem Pacer: ${state.draftFactor}")
        assertTrue(state.inDraftZone)
        assertTrue(state.draftSavingsPct >= 10)
    }

    @Test
    fun draftingIncreasesSpeedAtSamePower() {
        val route = flatRoute()
        val rider = RiderSetup(75.0, 8.0, 0.32, 0.0055, 250.0)
        val cfg = IndoorSessionConfig(
            route = route,
            mode = IndoorMode.SIM,
            rider = rider,
            startedAtEpochMs = 1_700_000_000_000L,
        )
        val solo = createIndoorSession(cfg)
        val drafted = createIndoorSession(cfg)
        drafted.applyDraftFactor(0.75)

        var t = 1000L
        repeat(60) {
            val tel = TrainerTelemetry(powerW = 220, cadenceRpm = 88.0, speedKmh = null, receivedMs = t)
            solo.step(t, SessionInput(tel, hrBpm = 140, trainerReady = true))
            drafted.step(t, SessionInput(tel, hrBpm = 140, trainerReady = true))
            t += 500L
        }
        assertTrue(
            drafted.state.speedMps > solo.state.speedMps + 0.4,
            "Mit 25% Windschatten schneller (${drafted.state.speedMps} vs ${solo.state.speedMps})",
        )
        assertEquals(25, drafted.currentDraftSavingsPct())
    }

    @Test
    fun skipErgStepAdvancesToNextInterval() {
        val route = flatRoute()
        val workout = WorkoutLibrary.byId("sst_2x15")!!.toErgWorkout(german = true)
        val cfg = IndoorSessionConfig(
            route = route,
            mode = IndoorMode.ERG,
            rider = RiderSetup(75.0, 8.0, 0.32, 0.0055, 250.0),
            workout = workout,
            capabilities = TrainerCapabilities(simulation = true, targetPower = true, minPowerW = 50, maxPowerW = 1000),
            startedAtEpochMs = 1_700_000_000_000L,
        )
        val session = createIndoorSession(cfg)
        val tel = TrainerTelemetry(powerW = 150, cadenceRpm = 85.0, speedKmh = null, receivedMs = 1000L)
        session.step(1000L, SessionInput(tel, hrBpm = 120, trainerReady = true))
        assertEquals(0, session.state.erg?.stepIndex)

        assertTrue(session.skipCurrentErgStep())
        assertEquals(1, session.state.erg?.stepIndex)
    }

    @Test
    fun powerMeterTrainerReportsTelemetryAndNoControllableCapabilities() {
        val pm = PowerMeterTrainer("Stages Left")
        var lastPower: Int? = null
        var lastConn: TrainerConnection? = null
        var lastCaps: TrainerCapabilities? = null
        pm.start(object : TrainerListener {
            override fun onConnection(state: TrainerConnection, capabilities: TrainerCapabilities) {
                lastConn = state
                lastCaps = capabilities
            }
            override fun onTelemetry(telemetry: TrainerTelemetry) {
                lastPower = telemetry.powerW
            }
            override fun onCommandFailed(command: TrainerCommand, reason: String) {}
        })
        assertEquals(TrainerConnection.READY, lastConn)
        assertEquals(false, lastCaps?.simulation)
        assertEquals(false, lastCaps?.targetPower)
        pm.pushMeasurement(1000L, powerW = 245.0, cadenceRpm = 90.0)
        assertEquals(245, lastPower)
        // Timeout after > 3s sets power to 0
        pm.tick(5000L)
        assertEquals(0, lastPower)
    }
}

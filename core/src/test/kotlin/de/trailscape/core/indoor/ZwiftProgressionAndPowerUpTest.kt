package de.trailscape.core.indoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZwiftProgressionAndPowerUpTest {

    @Test
    fun xpAwards20PerKmAndTriggersLevelUp() {
        val tracker = RideProgressionTracker(RiderProgression(totalXp = 985L, totalDrops = 500L))
        assertEquals(1, ZwiftLevels.levelForXp(985L))

        // 1.1 km gefahren -> +20 XP -> 1005 XP -> Level 2!
        val st = tracker.step(
            nowMs = 10_000L,
            dtS = 1.0,
            riddenM = 1100.0,
            powerW = 220,
            gradePct = 2.0,
            ergStepIndex = null,
            pacerGapM = 5.0,
        )
        assertEquals(1005L, st.totalXp)
        assertEquals(20L, st.sessionXp)
        assertEquals(2, st.level)
        assertEquals(2, st.levelUpTo)
        assertTrue(st.totalDrops > 500L)
        assertTrue(st.inPacerZone)
    }

    @Test
    fun pacerMultiplierRampsUpInZone() {
        val tracker = RideProgressionTracker(RiderProgression())
        var st = tracker.step(0L, 0.0, 0.0, 200, 0.0, null, 4.0)
        assertEquals(1.0, st.pacerMultiplier, 0.01)

        // 130 s in der ±25m Pacer-Zone -> Multiplikator erreicht 1.4x
        var now = 1000L
        repeat(130) {
            st = tracker.step(now, 1.0, it * 8.0, 200, 0.0, null, 3.0)
            now += 1000L
        }
        assertTrue(st.pacerMultiplier >= 1.4, "Pacer-Multiplikator sollte >= 1.4 sein: ${st.pacerMultiplier}")
    }

    @Test
    fun powerUpActivationModifiesSessionSpeed() {
        val ctrl = PowerUpController(initialHeld = PowerUpKind.AERO)
        assertEquals(PowerUpKind.AERO, ctrl.state.held)
        assertTrue(ctrl.activate())
        assertNull(ctrl.state.held)
        assertEquals(PowerUpKind.AERO, ctrl.state.active)
        val mods = ctrl.tick(1.0)
        assertEquals(0.75, mods.cdaMultiplier, 0.001)

        // Pruefen, dass Aero-Boost in IndoorSession schneller macht
        val pts = List(101) { i ->
            val d = i * 50.0
            IndoorRoutePoint(distM = d, lat = 50.0 + d / 111_000.0, lon = 7.0, eleM = 100.0)
        }
        val route = IndoorRoute("r", "Flat", pts, listOf(SurfaceSection(0.0, 5000.0, SurfaceKind.ASPHALT)), isLoop = true, source = IndoorRouteSource.NONE)
        val cfg = IndoorSessionConfig(route, IndoorMode.SIM, RiderSetup(75.0, 8.0, 0.32, 0.0055, 250.0), startedAtEpochMs = 1_700_000_000_000L)
        val base = createIndoorSession(cfg)
        val aero = createIndoorSession(cfg)
        aero.applyPowerUpModifiers(mods)

        var t = 1000L
        repeat(60) {
            val tel = TrainerTelemetry(powerW = 260, cadenceRpm = 90.0, speedKmh = null, receivedMs = t)
            base.step(t, SessionInput(tel, hrBpm = 150, trainerReady = true))
            aero.step(t, SessionInput(tel, hrBpm = 150, trainerReady = true))
            t += 500L
        }
        assertTrue(aero.state.speedMps > base.state.speedMps + 0.4, "Aero-Boost muss schneller sein (${aero.state.speedMps} vs ${base.state.speedMps})")

        // Nach Ablauf der 15 s ist Power-Up wieder inaktiv
        repeat(15) { ctrl.tick(1.0) }
        assertNull(ctrl.state.active)
        assertNotNull(ctrl.awardNext(gradePct = 6.0))
        assertEquals(PowerUpKind.FEATHER, ctrl.state.held)
    }
}

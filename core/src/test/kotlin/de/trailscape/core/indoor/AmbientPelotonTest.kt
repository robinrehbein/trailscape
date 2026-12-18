package de.trailscape.core.indoor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AmbientPelotonTest {

    private fun flatLoopRoute(lengthM: Double = 2000.0): IndoorRoute {
        val pts = (0..lengthM.toInt() step 50).map { d ->
            IndoorRoutePoint(
                distM = d.toDouble(),
                lat = 48.0 + d * 1e-5,
                lon = 11.0,
                eleM = 500.0,
            )
        }
        return IndoorRoute(
            id = "test_loop",
            name = "Test Loop",
            points = pts,
            surfaces = listOf(SurfaceSection(0.0, lengthM, SurfaceKind.ASPHALT)),
            isLoop = true,
            source = IndoorRouteSource.NONE,
        )
    }

    @Test
    fun initializesFiveCalibratedRidersAndChaseTarget() {
        val sim = AmbientPelotonSimulation(
            route = flatLoopRoute(),
            startDistM = 0.0,
            riderFtpW = 240.0,
            riderMassKg = 75.0,
        )
        val state = sim.step(0.1, riderDistM = 0.0, riderSpeedMps = 8.5)
        assertEquals(5, state.bots.size)
        assertEquals(listOf("Lukas", "Maren", "Tobi", "Nora", "Jan"), state.bots.map { it.name })
        assertNotNull(state.chaseTarget)
        assertTrue(state.chaseTarget.gapM in 8.0..110.0)
        assertTrue(sim.worldActors().all { it.lateralOffsetM != 0.0 })
        assertNotNull(sim.pickRideOnResponder(0.0))
    }

    @Test
    fun detectsOvertakeOnlyOncePerSpawnAndProvidesDraftAhead() {
        val sim = AmbientPelotonSimulation(
            route = flatLoopRoute(4000.0),
            startDistM = 100.0,
            riderFtpW = 200.0,
            riderMassKg = 75.0,
        )
        // Step 1: player moves close behind Lukas (Lukas starts around ~118m)
        var draftState = sim.step(0.05, riderDistM = 100.0, riderSpeedMps = 9.0)

        // Ride right behind Lukas as Lukas moves -> should trigger drafting
        repeat(15) {
            val lukasNow = draftState.bots.first { it.name == "Lukas" }.distM
            draftState = sim.step(0.2, riderDistM = lukasNow - 2.5, riderSpeedMps = 10.0)
        }
        assertTrue(draftState.draftFactor < 1.0, "Expected draft savings behind bot")
        assertTrue(draftState.inDraftZone)

        // Now surge past Lukas from behind to ahead
        val currentLukas = draftState.bots.first { it.name == "Lukas" }.distM
        draftState = sim.step(0.05, riderDistM = currentLukas - 2.0, riderSpeedMps = 12.0)
        val afterLukas = draftState.bots.first { it.name == "Lukas" }.distM
        val passState = sim.step(0.05, riderDistM = afterLukas + 3.0, riderSpeedMps = 12.0)
        assertNotNull(passState.justOvertaken)
        assertEquals("Lukas", passState.justOvertaken.riderName)
        assertEquals(10L, passState.justOvertaken.rewardXp)
        assertEquals(15L, passState.justOvertaken.rewardDrops)

        // Passing back and forth without despawn must NOT award overtake again
        val nextLukas = passState.bots.first { it.name == "Lukas" }.distM
        sim.step(0.05, riderDistM = nextLukas - 2.0, riderSpeedMps = 10.0)
        val secondPass = sim.step(0.05, riderDistM = nextLukas + 4.0, riderSpeedMps = 12.0)
        assertNull(secondPass.justOvertaken)
    }

    @Test
    fun respawnsBotsThatFallOutsideWindowAndBuildsNearbyList() {
        val sim = AmbientPelotonSimulation(route = flatLoopRoute(5000.0), startDistM = 0.0)
        // Jump player far ahead -> bots left behind should respawn within [-90..+240]
        val jumped = sim.step(0.1, riderDistM = 600.0, riderSpeedMps = 10.0)
        assertTrue(jumped.bots.all { it.distM in 510.0..840.0 })
        val nearby = sim.nearbyList(
            riderDistM = 600.0,
            riderSpeedMps = 10.0,
            riderPowerW = 240,
            riderMassKg = 75.0,
            selfLabel = "Du",
        )
        assertTrue(nearby.any { it.isSelf && it.name == "Du" })
        assertTrue(nearby.size >= 4)
    }
}

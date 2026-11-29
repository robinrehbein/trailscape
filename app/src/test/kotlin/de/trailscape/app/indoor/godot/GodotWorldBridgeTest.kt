package de.trailscape.app.indoor.godot

import de.trailscape.core.indoor.world.ActorState
import de.trailscape.core.indoor.world.CameraMode
import de.trailscape.core.indoor.world.PacerWorldActor
import de.trailscape.core.indoor.world.SkySetting
import de.trailscape.core.indoor.world.WorldState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GodotWorldBridgeTest {

    @Test
    fun commandsQueueAndDrainInOrder() {
        GodotWorldBridge.clear()
        GodotWorldBridge.enqueueLoadWorld(File("/tmp/world_test"))
        GodotWorldBridge.enqueueCamera(CameraMode.HANDLEBAR)
        GodotWorldBridge.enqueueSky(SkySetting(hourOfDay = 17.5, dayOfYear = 180, haze = 0.25))
        GodotWorldBridge.enqueueConfetti()

        val c1 = GodotWorldBridge.pollCommandJson()
        val c2 = GodotWorldBridge.pollCommandJson()
        val c3 = GodotWorldBridge.pollCommandJson()
        val c4 = GodotWorldBridge.pollCommandJson()
        val c5 = GodotWorldBridge.pollCommandJson()

        assertTrue(c1.contains("LOAD_WORLD") && c1.contains("world_test"))
        assertTrue(c2.contains("CAMERA") && c2.contains("HANDLEBAR"))
        assertTrue(c3.contains("SKY") && c3.contains("17.5"))
        assertTrue(c4.contains("CONFETTI"))
        assertEquals("", c5)
    }

    @Test
    fun worldStateEncodesRiderGhostPacerAndPack() {
        val state = WorldState(
            timeMs = 12345L,
            rider = ActorState(distM = 420.5, speedMps = 9.5, cadenceRpm = 88.0),
            ghost = ActorState(distM = 400.0, speedMps = 9.0, cadenceRpm = 85.0),
            paused = false,
            pacer = PacerWorldActor(distM = 425.0, speedMps = 9.6, cadenceRpm = 86.0, badgeColorHex = 0xFF10B981),
            packRiders = listOf(
                PacerWorldActor(distM = 422.5, speedMps = 9.6, cadenceRpm = 86.0),
                PacerWorldActor(distM = 428.0, speedMps = 9.6, cadenceRpm = 86.0),
            ),
        )
        val json = GodotWorldBridge.encodeWorldState(state)
        assertTrue(json.contains("\"distM\":420.5"))
        assertTrue(json.contains("\"ghost\""))
        assertTrue(json.contains("\"pacer\""))
        assertTrue(json.contains("\"pack\""))
    }
}

package de.trailscape.app.indoor

import de.trailscape.app.sensors.BleKanaele
import de.trailscape.core.BleKanal
import de.trailscape.core.indoor.TrainerCapabilities
import de.trailscape.core.indoor.TrainerCommand
import de.trailscape.core.indoor.TrainerConnection
import de.trailscape.core.indoor.TrainerListener
import de.trailscape.core.indoor.TrainerTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlePowerMeterSourceTest {

    @Test
    fun lifecycleAcquireReleaseAndNonControllableCapabilities() {
        var acquired = 0
        var released = 0
        var wall = 1_000L
        var channels = BleKanaele.AUS

        val source = BlePowerMeterSource(
            name = "Assioma Duo",
            wallClock = { wall },
            acquireBle = { acquired++ },
            releaseBle = { released++ },
            readChannels = { channels },
        )

        val connections = mutableListOf<Pair<TrainerConnection, TrainerCapabilities>>()
        val telemetry = mutableListOf<TrainerTelemetry>()
        val listener = object : TrainerListener {
            override fun onConnection(state: TrainerConnection, capabilities: TrainerCapabilities) {
                connections += state to capabilities
            }

            override fun onTelemetry(telemetrySample: TrainerTelemetry) {
                telemetry += telemetrySample
            }

            override fun onCommandFailed(command: TrainerCommand, reason: String) = Unit
        }

        source.start(listener)
        assertEquals(1, acquired)
        assertEquals(TrainerConnection.READY, connections.last().first)
        assertFalse(connections.last().second.simulation)
        assertFalse(connections.last().second.targetPower)

        // Fresh power + cadence sample
        wall = 2_000L
        channels = BleKanaele(
            puls = BleKanal.AUS,
            leistung = BleKanal(aktiv = true, wert = 240, zeitMs = 1_900L),
            trittfrequenz = BleKanal(aktiv = true, wert = 88, zeitMs = 1_900L),
        )
        source.tick(100L)
        assertEquals(1, telemetry.size)
        assertEquals(240, telemetry.last().powerW)
        assertEquals(88.0, telemetry.last().cadenceRpm!!, 0.01)

        // Commands are ignored safely
        source.send(TrainerCommand.SetTargetPower(300))

        // Unchanged packet timestamp -> after 3s without updates PowerMeterTrainer drops to 0W
        wall = 5_500L
        source.tick(3_200L)
        assertEquals(0, telemetry.last().powerW)

        source.stop()
        assertEquals(1, released)
        assertTrue(connections.last().first == TrainerConnection.OFF)
    }

    @Test
    fun staleChannelIsNotForwarded() {
        val wall = 20_000L
        val channels = BleKanaele(
            puls = BleKanal.AUS,
            leistung = BleKanal(aktiv = true, wert = 250, zeitMs = 10_000L),
            trittfrequenz = BleKanal.AUS,
        )
        val telemetry = mutableListOf<TrainerTelemetry>()
        val source = BlePowerMeterSource(
            wallClock = { wall },
            readChannels = { channels },
        )
        source.start(
            object : TrainerListener {
                override fun onConnection(state: TrainerConnection, capabilities: TrainerCapabilities) = Unit
                override fun onTelemetry(telemetrySample: TrainerTelemetry) {
                    telemetry += telemetrySample
                }

                override fun onCommandFailed(command: TrainerCommand, reason: String) = Unit
            },
        )
        source.tick(100L)
        assertTrue(telemetry.isEmpty())
    }
}

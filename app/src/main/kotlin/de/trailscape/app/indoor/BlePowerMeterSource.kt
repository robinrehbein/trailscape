package de.trailscape.app.indoor

import android.content.Context
import de.trailscape.app.sensors.BleKanaele
import de.trailscape.app.sensors.BleNutzer
import de.trailscape.app.sensors.BleSensors
import de.trailscape.core.indoor.IndoorTrainer
import de.trailscape.core.indoor.PowerMeterTrainer
import de.trailscape.core.indoor.TrainerCommand
import de.trailscape.core.indoor.TrainerListener

/**
 * Bindet einen gekoppelten BLE-Leistungsmesser (`BleSensors`, Profil 0x1818)
 * an [PowerMeterTrainer], sodass Indoor-Fahrten auch ohne steuerbaren
 * FTMS-Smarttrainer (z. B. klassische Rolle mit Powermeter) laufen.
 */
class BlePowerMeterSource(
    override val name: String = "Power Meter",
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val acquireBle: () -> Unit = {},
    private val releaseBle: () -> Unit = {},
    private val readChannels: () -> BleKanaele = { BleKanaele.AUS },
) : IndoorTrainer {

    constructor(context: Context, name: String) : this(
        name = name,
        wallClock = System::currentTimeMillis,
        acquireBle = { BleSensors.acquire(context.applicationContext, BleNutzer.INDOOR_POWER) },
        releaseBle = { BleSensors.release(BleNutzer.INDOOR_POWER) },
        readChannels = { BleSensors.kanaele.value },
    )

    private val delegate = PowerMeterTrainer(name)
    private var lastPowerTimeMs: Long? = null
    private var lastCadenceTimeMs: Long? = null

    override fun start(listener: TrainerListener) {
        lastPowerTimeMs = null
        lastCadenceTimeMs = null
        acquireBle()
        delegate.start(listener)
    }

    override fun tick(nowMs: Long) {
        val channels = readChannels()
        val wallNow = wallClock()
        val power = channels.leistung
        val cad = channels.trittfrequenz

        val powerTime = power.zeitMs
        val freshPower = power.aktiv &&
            power.wert != null &&
            powerTime != null &&
            wallNow - powerTime <= MAX_AGE_MS &&
            powerTime != lastPowerTimeMs

        val cadTime = cad.zeitMs
        val freshCad = cad.aktiv &&
            cad.wert != null &&
            cadTime != null &&
            wallNow - cadTime <= MAX_AGE_MS &&
            cadTime != lastCadenceTimeMs

        if (freshPower || freshCad) {
            if (freshPower) lastPowerTimeMs = powerTime
            if (freshCad) lastCadenceTimeMs = cadTime
            delegate.pushMeasurement(
                nowMs = nowMs,
                powerW = if (freshPower) power.wert!!.toDouble() else null,
                cadenceRpm = if (freshCad) cad.wert!!.toDouble() else null,
            )
        }
        delegate.tick(nowMs)
    }

    override fun send(command: TrainerCommand) {
        delegate.send(command)
    }

    override fun stop() {
        delegate.stop()
        releaseBle()
    }

    companion object {
        const val MAX_AGE_MS = 5_000L
    }
}

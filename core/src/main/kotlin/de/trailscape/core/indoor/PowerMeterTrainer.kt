package de.trailscape.core.indoor

import kotlin.math.roundToInt

/**
 * # Leistungsmesser / klassische Rolle als Indoor-Trainer
 *
 * Ermoeglicht Indoor-Fahrten auch **ohne** FTMS-Smarttrainer — allein ueber
 * einen BLE-Leistungsmesser (Cycling Power Service `0x1818`) oder ein
 * klassisches Rollentraining mit Leistungssensor (Zwift-Paritaet fuer
 * „Power Source“ ohne steuerbaren Widerstand).
 *
 * Alle eingehenden [TrainerCommand]s (Steigung/ERG) werden still ignoriert,
 * weil das Geraet keinen steuerbaren Widerstand besitzt; [capabilities] meldet
 * `simulation = false, targetPower = false`.
 */
class PowerMeterTrainer(
    override val name: String = "Power Meter",
) : IndoorTrainer {
    @Volatile
    private var listener: TrainerListener? = null

    @Volatile
    private var connected: Boolean = false

    @Volatile
    private var latestPowerW: Int? = null

    @Volatile
    private var latestCadenceRpm: Double? = null

    @Volatile
    private var latestAtMs: Long = 0L

    private var connection: TrainerConnection = TrainerConnection.OFF

    private val capabilities: TrainerCapabilities = TrainerCapabilities(
        simulation = false,
        targetPower = false,
        minPowerW = 0,
        maxPowerW = 2000,
        reportsCadence = true,
    )

    override fun start(listener: TrainerListener) {
        this.listener = listener
        connected = true
        setConnection(TrainerConnection.READY)
    }

    override fun stop() {
        connected = false
        setConnection(TrainerConnection.OFF)
        listener = null
    }

    override fun send(command: TrainerCommand) {
        // Reiner Leistungsmesser hat keinen steuerbaren Widerstand — Befehle sind No-Op.
    }

    /** Reicht einen neuen Leistungs-/Kadenzwert vom BLE-Sensor hinein. */
    fun pushMeasurement(nowMs: Long, powerW: Double?, cadenceRpm: Double? = null) {
        if (powerW != null && powerW.isFinite()) latestPowerW = powerW.coerceAtLeast(0.0).roundToInt()
        if (cadenceRpm != null && cadenceRpm.isFinite()) latestCadenceRpm = cadenceRpm.coerceAtLeast(0.0)
        latestAtMs = nowMs
        if (connected) {
            if (connection != TrainerConnection.READY) setConnection(TrainerConnection.READY)
            listener?.onTelemetry(
                TrainerTelemetry(
                    powerW = latestPowerW,
                    cadenceRpm = latestCadenceRpm,
                    speedKmh = null,
                    receivedMs = nowMs,
                ),
            )
        }
    }

    override fun tick(nowMs: Long) {
        if (!connected) return
        if (latestAtMs > 0L && nowMs - latestAtMs <= 3000L) {
            return
        }
        // Nach 3 s ohne Paket: 0 W und 0 U/min melden, damit Auto-Pause greift
        if (latestAtMs > 0L && nowMs - latestAtMs > 3000L && (latestPowerW != 0 || (latestCadenceRpm ?: 0.0) > 0.0)) {
            latestPowerW = 0
            latestCadenceRpm = 0.0
            listener?.onTelemetry(
                TrainerTelemetry(
                    powerW = 0,
                    cadenceRpm = 0.0,
                    speedKmh = null,
                    receivedMs = nowMs,
                ),
            )
        }
    }

    private fun setConnection(next: TrainerConnection) {
        if (connection == next) return
        connection = next
        listener?.onConnection(next, capabilities)
    }
}

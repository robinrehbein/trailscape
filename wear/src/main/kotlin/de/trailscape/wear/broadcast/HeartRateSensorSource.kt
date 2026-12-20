package de.trailscape.wear.broadcast

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.health.services.client.HealthServices
import androidx.health.services.client.MeasureCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.DeltaDataType
import androidx.health.services.client.getCapabilities
import kotlin.math.roundToInt

/**
 * Liest den optischen Pulssensor der Uhr fuer das BLE-Pulssenden — ganz ohne
 * GPS und ohne den `ExerciseClient` zu belegen.
 *
 * Primaer ueber `Sensor.TYPE_HEART_RATE` (schnell, sparsam, blockiert weder
 * Samsung Health noch eine andere Trainingsaufzeichnung). Meldet ein Geraet
 * keinen klassischen HR-Sensor — oder liefert `TYPE_HEART_RATE` waehrend des
 * Watchdog-Fensters keinen einzigen Messwert — schaltet [starteMeasureClientFallback]
 * nahtlos auf Health Services' `MeasureClient` um.
 */
internal class HeartRateSensorSource(private val context: Context) {

    enum class Quelle {
        KEINE,
        ANDROID_SENSOR,
        MEASURE_CLIENT,
    }

    private val lock = Any()
    private var sensorManager: SensorManager? = null
    private var sensorListener: SensorEventListener? = null
    private var measureCallback: MeasureCallback? = null
    private var generation = 0L

    @Volatile
    private var letzteGenauigkeit = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM

    @Volatile
    var aktiveQuelle: Quelle = Quelle.KEINE
        private set

    /** Startet die Messung (primaer `TYPE_HEART_RATE`, sonst `MeasureClient`). */
    suspend fun starte(onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit): Boolean {
        stoppe()
        if (starteAndroidSensor(onMesswert)) {
            return true
        }
        return starteMeasureClientFallback(onMesswert)
    }

    /**
     * Schaltet explizit auf Health Services `MeasureClient` um (z. B. wenn
     * `TYPE_HEART_RATE` auf einer Uhr zwar registriert, aber stumm bleibt).
     */
    suspend fun wechsleAufMeasureClient(onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit): Boolean {
        if (aktiveQuelle == Quelle.MEASURE_CLIENT) return true
        stoppe()
        val ok = starteMeasureClientFallback(onMesswert)
        if (!ok) {
            // Falls MeasureClient nicht verfuegbar ist, zurueck auf den normalen Sensor.
            return starteAndroidSensor(onMesswert)
        }
        return true
    }

    /** Registriert die aktuell aktive Sensorquelle neu (Recovery bei eingefrorenem Sensor). */
    suspend fun neustarteAktiveQuelle(onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit): Boolean {
        val vorher = aktiveQuelle
        stoppe()
        return when (vorher) {
            Quelle.MEASURE_CLIENT -> starteMeasureClientFallback(onMesswert) || starteAndroidSensor(onMesswert)
            else -> starteAndroidSensor(onMesswert) || starteMeasureClientFallback(onMesswert)
        }
    }

    /** Beendet alle aktiven Sensor-Registrierungen. */
    fun stoppe() {
        val (manager, listener, callback) = synchronized(lock) {
            generation++
            val m = sensorManager
            val l = sensorListener
            val c = measureCallback
            sensorManager = null
            sensorListener = null
            measureCallback = null
            aktiveQuelle = Quelle.KEINE
            Triple(m, l, c)
        }

        if (listener != null) {
            runCatching { manager?.unregisterListener(listener) }
        }
        if (callback != null) {
            runCatching {
                HealthServices.getClient(context.applicationContext)
                    .measureClient
                    .unregisterMeasureCallbackAsync(DataType.HEART_RATE_BPM, callback)
            }
        }
    }

    private fun starteAndroidSensor(onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit): Boolean {
        val manager = context.getSystemService(SensorManager::class.java) ?: return false
        val hrSensor = manager.getDefaultSensor(Sensor.TYPE_HEART_RATE) ?: return false

        letzteGenauigkeit = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.accuracy != SensorManager.SENSOR_STATUS_NO_CONTACT &&
                    event.accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
                ) {
                    letzteGenauigkeit = event.accuracy
                }
                val keinKontakt = event.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT ||
                    event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
                    letzteGenauigkeit == SensorManager.SENSOR_STATUS_NO_CONTACT
                if (keinKontakt) {
                    onMesswert(null, false)
                    return
                }
                val bpm = event.values.firstOrNull()?.takeIf { it.isFinite() }?.roundToInt()
                if (bpm != null && bpm in HeartRateSignalFilter.GUELTIGER_PULSBEREICH) {
                    onMesswert(bpm, true)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                letzteGenauigkeit = accuracy
                if (accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT ||
                    accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
                ) {
                    onMesswert(null, false)
                }
            }
        }

        val registriert = runCatching {
            manager.registerListener(
                listener,
                hrSensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                0,
            )
        }.getOrDefault(false)

        if (!registriert) return false
        synchronized(lock) {
            sensorManager = manager
            sensorListener = listener
            aktiveQuelle = Quelle.ANDROID_SENSOR
        }
        return true
    }

    private suspend fun starteMeasureClientFallback(
        onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit,
    ): Boolean {
        val startGen = synchronized(lock) { generation }
        return try {
            val client = HealthServices.getClient(context.applicationContext).measureClient
            val caps = client.getCapabilities()
            if (DataType.HEART_RATE_BPM !in caps.supportedDataTypesMeasure) {
                return false
            }

            val callback = object : MeasureCallback {
                override fun onAvailabilityChanged(
                    dataType: DeltaDataType<*, *>,
                    availability: Availability,
                ) {
                    if (dataType != DataType.HEART_RATE_BPM) return
                    when (availability) {
                        DataTypeAvailability.UNAVAILABLE,
                        DataTypeAvailability.UNAVAILABLE_DEVICE_OFF_BODY,
                        -> onMesswert(null, false)

                        else -> Unit
                    }
                }

                override fun onDataReceived(data: DataPointContainer) {
                    val punkte = data.getData(DataType.HEART_RATE_BPM)
                    val letzter = punkte.lastOrNull()?.value?.takeIf { it.isFinite() }?.roundToInt() ?: return
                    if (letzter in HeartRateSignalFilter.GUELTIGER_PULSBEREICH) {
                        onMesswert(letzter, true)
                    }
                }
            }

            val uebernommen = synchronized(lock) {
                if (generation != startGen) {
                    false
                } else {
                    measureCallback = callback
                    aktiveQuelle = Quelle.MEASURE_CLIENT
                    true
                }
            }
            if (!uebernommen) {
                return false
            }
            client.registerMeasureCallback(DataType.HEART_RATE_BPM, callback)
            true
        } catch (_: Exception) {
            synchronized(lock) {
                measureCallback = null
                if (aktiveQuelle == Quelle.MEASURE_CLIENT) aktiveQuelle = Quelle.KEINE
            }
            false
        }
    }
}

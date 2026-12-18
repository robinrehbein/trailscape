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
 * Samsung Health noch eine andere Trainingsaufzeichnung). Nur wenn ein Geraet
 * keinen klassischen HR-Sensor meldet, faellt die Quelle auf Health Services'
 * `MeasureClient` zurueck.
 */
internal class HeartRateSensorSource(private val context: Context) {

    private var sensorManager: SensorManager? = null
    private var sensorListener: SensorEventListener? = null
    private var measureCallback: MeasureCallback? = null
    @Volatile
    private var letzteGenauigkeit = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM

    /** Startet die Messung und meldet jeden neuen Puls- oder Kontaktstatus. */
    suspend fun starte(onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit): Boolean {
        stoppe()

        val manager = context.getSystemService(SensorManager::class.java)
        val hrSensor = manager?.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (manager != null && hrSensor != null) {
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
                    if (bpm != null && bpm in GUELTIGER_PULSBEREICH) {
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
            val registriert = manager.registerListener(
                listener,
                hrSensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                0,
            )
            if (registriert) {
                sensorManager = manager
                sensorListener = listener
                return true
            }
        }

        return starteMeasureClientFallback(onMesswert)
    }

    /** Beendet alle aktiven Sensor-Registrierungen. */
    fun stoppe() {
        sensorListener?.let { listener ->
            runCatching { sensorManager?.unregisterListener(listener) }
        }
        sensorListener = null
        sensorManager = null

        measureCallback?.let { callback ->
            runCatching {
                HealthServices.getClient(context.applicationContext)
                    .measureClient
                    .unregisterMeasureCallbackAsync(DataType.HEART_RATE_BPM, callback)
            }
        }
        measureCallback = null
    }

    private suspend fun starteMeasureClientFallback(
        onMesswert: (bpm: Int?, kontakt: Boolean?) -> Unit,
    ): Boolean {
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
                    if (letzter in GUELTIGER_PULSBEREICH) {
                        onMesswert(letzter, true)
                    }
                }
            }

            measureCallback = callback
            client.registerMeasureCallback(DataType.HEART_RATE_BPM, callback)
            true
        } catch (_: Exception) {
            measureCallback = null
            false
        }
    }

    companion object {
        private val GUELTIGER_PULSBEREICH = 25..250
    }
}

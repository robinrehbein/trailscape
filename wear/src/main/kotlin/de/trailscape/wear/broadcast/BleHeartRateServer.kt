package de.trailscape.wear.broadcast

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import de.trailscape.core.BLE_KOERPERPOSITION_HANDGELENK
import de.trailscape.core.BleUuids
import de.trailscape.core.kodierePulsMessung
import java.util.UUID

/**
 * Stellt die Uhr als standardisierten BLE-Pulsgurt (Heart Rate Profile `0x180D` /
 * Measurement `0x2A37` + Body Sensor Location `0x2A38`) bereit.
 *
 * Wichtig fuer die Zuverlaessigkeit auf Wear OS:
 *  * Das Advertising startet erst im `onServiceAdded`-Callback, damit Clients
 *    das Geraet nie entdecken, bevor der GATT-Dienst `0x180D` registriert ist.
 *  * Das primaere Werbepaket traegt ausschliesslich die 16-Bit-Service-UUID
 *    (bleibt sicher unter 31 Bytes); der Geraetename wandert in die Scan-Response.
 *    Schlaegt das wegen eines ueberlangen Uhrennamens mit `DATA_TOO_LARGE` fehl,
 *    wird einmalig ohne Scan-Response neu versucht.
 *  * Nach dem Trennen eines Empfaengers wird das Advertising automatisch neu
 *    gestartet, damit Zwift oder ein Radcomputer sofort wieder verbinden koennen.
 */
internal class BleHeartRateServer(
    private val context: Context,
    private val listener: Listener,
) {

    /** Rueckmeldungen an den umgebenden Vordergrunddienst. */
    interface Listener {
        fun onAdvertisingAktiv()
        fun onVerbindungGeaendert(anzahl: Int, ersterGeraeteName: String?)
        fun onAbonnentHinzugefuegt()
        fun onFehler(fehlerTyp: FehlerTyp)
    }

    /** Kategorisierte Start- oder Betriebsfehler des BLE-Servers. */
    enum class FehlerTyp {
        BLUETOOTH_AUS,
        NICHT_UNTERSTUETZT,
        KEINE_BERECHTIGUNG,
        ADVERTISING_FEHLER,
    }

    private val lock = Any()
    private val verbundeneGeraete = LinkedHashMap<String, BluetoothDevice>()
    private val abonnenten = LinkedHashMap<String, BluetoothDevice>()

    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var pulsCharacteristic: BluetoothGattCharacteristic? = null
    private var laeuft = false
    private var advertisingAktiv = false
    private var versuchOhneScanResponse = false

    private val gattCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            val aktiv = synchronized(lock) { laeuft }
            if (!aktiv) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
                return
            }
            starteAdvertising(mitScanResponse = true)
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            var anzahl = 0
            var ersterName: String? = null
            var sollNeuWerben = false

            synchronized(lock) {
                if (!laeuft) return
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        verbundeneGeraete[device.address] = device
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        verbundeneGeraete.remove(device.address)
                        abonnenten.remove(device.address)
                        sollNeuWerben = verbundeneGeraete.isEmpty()
                    }
                }
                anzahl = verbundeneGeraete.size
                ersterName = verbundeneGeraete.values.firstOrNull()?.let(::sichererGeraeteName)
            }

            listener.onVerbindungGeaendert(anzahl, ersterName)
            if (sollNeuWerben) {
                starteAdvertising(mitScanResponse = !versuchOhneScanResponse)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val server = synchronized(lock) { gattServer } ?: return
            try {
                if (characteristic.uuid == KOERPERPOSITION_UUID) {
                    val antwort = if (offset == 0) byteArrayOf(BLE_KOERPERPOSITION_HANDGELENK) else ByteArray(0)
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, antwort)
                } else {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                }
            } catch (_: SecurityException) {
                listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor,
        ) {
            val server = synchronized(lock) { gattServer } ?: return
            try {
                if (descriptor.uuid == CCCD_UUID) {
                    val aktiv = synchronized(lock) { abonnenten.containsKey(device.address) }
                    val wert = if (aktiv) {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                    }
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, wert)
                } else {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                }
            } catch (_: SecurityException) {
                listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val server = synchronized(lock) { gattServer } ?: return
            if (descriptor.uuid != CCCD_UUID) {
                if (responseNeeded) {
                    runCatching {
                        server.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
                    }
                }
                return
            }

            val aktivieren = value != null && (
                value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ||
                    value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                )
            var neuAbonniert = false
            synchronized(lock) {
                if (aktivieren) {
                    neuAbonniert = !abonnenten.containsKey(device.address)
                    abonnenten[device.address] = device
                } else {
                    abonnenten.remove(device.address)
                }
            }

            if (responseNeeded) {
                try {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
                } catch (_: SecurityException) {
                    listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
                    return
                }
            }

            if (neuAbonniert) {
                listener.onAbonnentHinzugefuegt()
            }
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            val aktiv = synchronized(lock) {
                if (!laeuft) return
                advertisingAktiv = true
                true
            }
            if (aktiv) {
                listener.onAdvertisingAktiv()
            }
        }

        override fun onStartFailure(errorCode: Int) {
            val sollOhneNameNochmal = synchronized(lock) {
                advertisingAktiv = false
                if (!laeuft) return
                if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE && !versuchOhneScanResponse) {
                    versuchOhneScanResponse = true
                    true
                } else {
                    false
                }
            }
            if (sollOhneNameNochmal) {
                starteAdvertising(mitScanResponse = false)
            } else {
                listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
            }
        }
    }

    /** Oeffnet den GATT-Server und registriert den Heart-Rate-Dienst (`0x180D`). */
    @SuppressLint("MissingPermission")
    fun starte(): Boolean {
        val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
        val adapter: BluetoothAdapter? = bluetoothManager?.adapter
        if (adapter == null) {
            listener.onFehler(FehlerTyp.NICHT_UNTERSTUETZT)
            return false
        }
        if (!adapter.isEnabled) {
            listener.onFehler(FehlerTyp.BLUETOOTH_AUS)
            return false
        }
        val bleAdvertiser = adapter.bluetoothLeAdvertiser
        if (bleAdvertiser == null) {
            listener.onFehler(FehlerTyp.NICHT_UNTERSTUETZT)
            return false
        }

        stoppe()

        return try {
            val server = bluetoothManager.openGattServer(context, gattCallback)
            if (server == null) {
                listener.onFehler(FehlerTyp.NICHT_UNTERSTUETZT)
                return false
            }

            val hrChar = BluetoothGattCharacteristic(
                HR_MEASUREMENT_UUID,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                0,
            ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        CCCD_UUID,
                        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
                    ),
                )
            }

            val positionChar = BluetoothGattCharacteristic(
                KOERPERPOSITION_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            )

            val service = BluetoothGattService(
                HR_SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            ).apply {
                addCharacteristic(hrChar)
                addCharacteristic(positionChar)
            }

            synchronized(lock) {
                advertiser = bleAdvertiser
                gattServer = server
                pulsCharacteristic = hrChar
                versuchOhneScanResponse = false
                laeuft = true
            }

            if (!server.addService(service)) {
                stoppe()
                listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
                return false
            }
            true
        } catch (_: SecurityException) {
            stoppe()
            listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
            false
        }
    }

    /** Sendet den kodierten Pulswert an alle aktuell abonnierten BLE-Empfaenger. */
    @SuppressLint("MissingPermission")
    fun sendePuls(bpm: Int, kontakt: Boolean?) {
        val (server, characteristic, ziele) = synchronized(lock) {
            if (!laeuft) return
            val s = gattServer ?: return
            val c = pulsCharacteristic ?: return
            if (abonnenten.isEmpty()) return
            Triple(s, c, abonnenten.values.toList())
        }

        val nutzlast = kodierePulsMessung(bpm, kontakt)
        for (device in ziele) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    server.notifyCharacteristicChanged(device, characteristic, false, nutzlast)
                } else {
                    @Suppress("DEPRECATION")
                    characteristic.value = nutzlast
                    @Suppress("DEPRECATION")
                    server.notifyCharacteristicChanged(device, characteristic, false)
                }
            } catch (_: SecurityException) {
                listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
                return
            } catch (_: Exception) {
                // Einzelne abgebrochene Zustellung bricht den Takt nicht ab.
            }
        }
    }

    /** Stoppt BLE-Advertising und schliesst den GATT-Server sauber. */
    @SuppressLint("MissingPermission")
    fun stoppe() {
        val (bleAdvertiser, server, warAdvertising) = synchronized(lock) {
            laeuft = false
            val adv = advertiser
            val s = gattServer
            val aktiv = advertisingAktiv
            advertiser = null
            gattServer = null
            pulsCharacteristic = null
            advertisingAktiv = false
            verbundeneGeraete.clear()
            abonnenten.clear()
            Triple(adv, s, aktiv)
        }
        if (warAdvertising && bleAdvertiser != null) {
            runCatching { bleAdvertiser.stopAdvertising(advertiseCallback) }
        }
        if (server != null) {
            runCatching { server.clearServices() }
            runCatching { server.close() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun starteAdvertising(mitScanResponse: Boolean) {
        val (bleAdvertiser, warAktiv) = synchronized(lock) {
            if (!laeuft) return
            val adv = advertiser ?: return
            val aktiv = advertisingAktiv
            advertisingAktiv = false
            adv to aktiv
        }

        if (warAktiv) {
            runCatching { bleAdvertiser.stopAdvertising(advertiseCallback) }
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(HR_SERVICE_UUID))
            .build()

        val scanResponse = if (mitScanResponse) {
            AdvertiseData.Builder()
                .setIncludeDeviceName(true)
                .build()
        } else {
            null
        }

        try {
            if (scanResponse != null) {
                bleAdvertiser.startAdvertising(settings, data, scanResponse, advertiseCallback)
            } else {
                bleAdvertiser.startAdvertising(settings, data, advertiseCallback)
            }
        } catch (_: SecurityException) {
            listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
        } catch (_: Exception) {
            listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
        }
    }

    @SuppressLint("MissingPermission")
    private fun sichererGeraeteName(device: BluetoothDevice): String? =
        try {
            device.name?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        }

    companion object {
        private val HR_SERVICE_UUID: UUID = UUID.fromString(BleUuids.DIENST_HERZFREQUENZ)
        private val HR_MEASUREMENT_UUID: UUID = UUID.fromString(BleUuids.MESSUNG_HERZFREQUENZ)
        private val KOERPERPOSITION_UUID: UUID = UUID.fromString(BleUuids.KOERPERPOSITION_SENSOR)
        private val CCCD_UUID: UUID = UUID.fromString(BleUuids.CCCD)
    }
}

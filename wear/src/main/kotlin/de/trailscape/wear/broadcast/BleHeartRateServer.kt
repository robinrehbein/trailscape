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
import android.bluetooth.BluetoothStatusCodes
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
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Stellt die Uhr als vollstaendig standardkonformen BLE-Pulssensor fuer Zwift,
 * Radcomputer und Indoor-Apps bereit:
 *
 *  * **Heart Rate Service (`0x180D`)**: Measurement (`0x2A37`, Notify + CCCD)
 *    und Body Sensor Location (`0x2A38`, Read = Wrist `0x02`).
 *  * **Battery Service (`0x180F`)**: Battery Level (`0x2A19`, Read + Notify +
 *    CCCD), damit Zwift den Akkustand der Uhr im Pairing-Screen anzeigt.
 *  * **Device Information Service (`0x180A`)**: Manufacturer (`0x2A29`),
 *    Model (`0x2A24`) und Firmware Revision (`0x2A26`).
 *
 * ## Wear-OS- & Zwift-Besonderheiten
 *  * **Sequentielle Service-Registrierung:** Android erlaubt jeweils nur einen
 *    offenen `addService()`-Aufruf gleichzeitig. Alle drei Dienste werden
 *    nacheinander ueber `onServiceAdded` registriert; das Advertising startet
 *    erst, wenn alle Dienste bereitstehen.
 *  * **Nur echte HR-Abonnenten zaehlen:** Auf Wear OS ist das gekoppelte
 *    Smartphone fast immer per GATT-Link verbunden. Erst das Einschalten der
 *    HR-Notifications (`0x2A37` CCCD) macht ein Geraet zum HR-Empfaenger;
 *    solange weniger als [BleGattHelpers.MAX_HR_ABONNENTEN] HR-Empfaenger
 *    abonniert haben, bleibt das Advertising aktiv, damit Zwift die Uhr
 *    zuverlaessig findet.
 *  * **Schnelles Pairing:** Ohne verbundenen HR-Empfaenger wird mit
 *    `ADVERTISE_MODE_LOW_LATENCY` (100 ms) geworben; ab dem ersten Empfaenger
 *    schaltet der Server fuer eventuelle Zweitgeraete auf `BALANCED`.
 */
internal class BleHeartRateServer(
    private val context: Context,
    private val listener: Listener,
    private val firmwareVersion: String = "2.0",
) {

    /** Rueckmeldungen an den umgebenden Vordergrunddienst. */
    interface Listener {
        fun onAdvertisingAktiv(geraeteName: String?)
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

    private data class Abonnent(
        val device: BluetoothDevice,
        val confirm: Boolean,
    )

    private val lock = Any()
    private val hrAbonnenten = LinkedHashMap<String, Abonnent>()
    private val akkuAbonnenten = LinkedHashMap<String, Abonnent>()
    private val ausstehendeDienste = ArrayDeque<BluetoothGattService>()

    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var pulsCharacteristic: BluetoothGattCharacteristic? = null
    private var akkuCharacteristic: BluetoothGattCharacteristic? = null
    private var laeuft = false
    private var advertisingAktiv = false
    private var advertisingSchnell = false
    private var versuchOhneScanResponse = false
    @Volatile
    private var aktuellerAkkuProzent = 100
    private var eigenerAdapterName: String? = null

    private val herstellerBytes = "Trailscape".toByteArray(StandardCharsets.UTF_8)
    private val modellBytes = (Build.MODEL?.takeIf { it.isNotBlank() } ?: "Wear OS Watch")
        .toByteArray(StandardCharsets.UTF_8)
    private val firmwareBytes = firmwareVersion.toByteArray(StandardCharsets.UTF_8)

    private val gattCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            val naechster: BluetoothGattService?
            val server: BluetoothGattServer?
            val alleFertig: Boolean

            synchronized(lock) {
                if (!laeuft) return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    naechster = null
                    server = null
                    alleFertig = false
                } else {
                    server = gattServer
                    naechster = ausstehendeDienste.removeFirstOrNull()
                    alleFertig = naechster == null
                }
            }

            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
                return
            }

            if (naechster != null && server != null) {
                try {
                    @SuppressLint("MissingPermission")
                    val ok = server.addService(naechster)
                    if (!ok) {
                        listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
                    }
                } catch (_: SecurityException) {
                    listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
                }
            } else if (alleFertig) {
                aktualisiereAdvertisingFallsNoetig(erzwingeNeustart = true)
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            var anzahlGeaendert = false
            var anzahl = 0
            var ersterName: String? = null
            var sollAdvertisingPruefen = false
            var erzwingeAdvertisingNeustart = false

            synchronized(lock) {
                if (!laeuft) return
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        // Nur neu starten, falls Advertising noch nicht laeuft —
                        // ein laufendes Advertising beim Verbindungsaufbau von Zwift
                        // nicht unnoetig unterbrechen.
                        if (BleGattHelpers.sollWerben(hrAbonnenten.size) && !advertisingAktiv) {
                            sollAdvertisingPruefen = true
                        }
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        val warHrAbonnent = hrAbonnenten.remove(device.address) != null
                        akkuAbonnenten.remove(device.address)
                        if (warHrAbonnent) {
                            anzahlGeaendert = true
                            anzahl = hrAbonnenten.size
                            ersterName = hrAbonnenten.values.firstOrNull()?.device?.let(::sichererGeraeteName)
                        }
                        if (BleGattHelpers.sollWerben(hrAbonnenten.size)) {
                            sollAdvertisingPruefen = true
                            erzwingeAdvertisingNeustart = true
                        }
                    }
                }
            }

            if (anzahlGeaendert) {
                listener.onVerbindungGeaendert(anzahl, ersterName)
            }
            if (sollAdvertisingPruefen) {
                aktualisiereAdvertisingFallsNoetig(erzwingeNeustart = erzwingeAdvertisingNeustart)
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
            val akku = synchronized(lock) { aktuellerAkkuProzent }
            val nutzlast: ByteArray? = when (characteristic.uuid) {
                KOERPERPOSITION_UUID -> byteArrayOf(BLE_KOERPERPOSITION_HANDGELENK)
                AKKUSTAND_UUID -> BleGattHelpers.kodiereAkkustand(akku)
                HERSTELLER_NAME_UUID -> herstellerBytes
                MODELL_NUMMER_UUID -> modellBytes
                FIRMWARE_VERSION_UUID -> firmwareBytes
                else -> null
            }

            try {
                if (nutzlast == null) {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                    return
                }
                val slice = BleGattHelpers.sliceForReadOffset(nutzlast, offset)
                if (slice == null) {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
                } else {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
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
                if (descriptor.uuid != CCCD_UUID) {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                    return
                }
                val charUuid = descriptor.characteristic?.uuid
                val abo = synchronized(lock) {
                    when (charUuid) {
                        HR_MEASUREMENT_UUID -> hrAbonnenten[device.address]
                        AKKUSTAND_UUID -> akkuAbonnenten[device.address]
                        else -> null
                    }
                }
                val wert = when {
                    abo == null -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                    abo.confirm -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    else -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                }
                val slice = BleGattHelpers.sliceForReadOffset(wert, offset)
                if (slice == null) {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
                } else {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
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
            if (descriptor.uuid != CCCD_UUID || offset != 0 || preparedWrite) {
                if (responseNeeded) {
                    runCatching {
                        val code = when {
                            offset != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                            else -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                        }
                        server.sendResponse(device, requestId, code, offset, null)
                    }
                }
                return
            }

            val istNotify = value != null && value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            val istIndicate = value != null && value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
            val istDisable = value != null && value.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
            if (!istNotify && !istIndicate && !istDisable) {
                if (responseNeeded) {
                    runCatching {
                        val code = if (value == null || value.size != 2) {
                            BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                        } else {
                            BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                        }
                        server.sendResponse(device, requestId, code, offset, null)
                    }
                }
                return
            }
            val aktivieren = istNotify || istIndicate
            val charUuid = descriptor.characteristic?.uuid

            var hrNeuAbonniert = false
            var hrAnzahlGeaendert = false
            var hrAnzahl = 0
            var ersterName: String? = null
            var akkuNeuAbonniert = false

            synchronized(lock) {
                when (charUuid) {
                    HR_MEASUREMENT_UUID -> {
                        if (aktivieren) {
                            hrNeuAbonniert = !hrAbonnenten.containsKey(device.address)
                            hrAbonnenten[device.address] = Abonnent(device, confirm = istIndicate)
                            hrAnzahlGeaendert = hrNeuAbonniert
                        } else {
                            hrAnzahlGeaendert = hrAbonnenten.remove(device.address) != null
                        }
                        hrAnzahl = hrAbonnenten.size
                        ersterName = hrAbonnenten.values.firstOrNull()?.device?.let(::sichererGeraeteName)
                    }

                    AKKUSTAND_UUID -> {
                        if (aktivieren) {
                            akkuNeuAbonniert = !akkuAbonnenten.containsKey(device.address)
                            akkuAbonnenten[device.address] = Abonnent(device, confirm = istIndicate)
                        } else {
                            akkuAbonnenten.remove(device.address)
                        }
                    }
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

            if (hrAnzahlGeaendert) {
                listener.onVerbindungGeaendert(hrAnzahl, ersterName)
                aktualisiereAdvertisingFallsNoetig(erzwingeNeustart = false)
            }
            if (hrNeuAbonniert) {
                listener.onAbonnentHinzugefuegt()
            }
            if (akkuNeuAbonniert) {
                sendeAkkuStand(aktuellerAkkuProzent, erzwingeSenden = true)
            }
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            val (aktiv, name) = synchronized(lock) {
                if (!laeuft) return
                advertisingAktiv = true
                true to eigenerAdapterName
            }
            if (aktiv) {
                listener.onAdvertisingAktiv(name)
            }
        }

        override fun onStartFailure(errorCode: Int) {
            if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                val (aktiv, name) = synchronized(lock) {
                    if (!laeuft) return
                    advertisingAktiv = true
                    true to eigenerAdapterName
                }
                if (aktiv) {
                    listener.onAdvertisingAktiv(name)
                }
                return
            }
            val (sollOhneNameNochmal, aktuelleAbonnenten) = synchronized(lock) {
                advertisingAktiv = false
                if (!laeuft) return
                if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE && !versuchOhneScanResponse) {
                    versuchOhneScanResponse = true
                    true to hrAbonnenten.size
                } else {
                    false to hrAbonnenten.size
                }
            }
            if (sollOhneNameNochmal) {
                starteAdvertising(
                    mitScanResponse = false,
                    schnell = BleGattHelpers.nutzeSchnellesAdvertising(aktuelleAbonnenten),
                )
            } else {
                listener.onFehler(FehlerTyp.ADVERTISING_FEHLER)
            }
        }
    }

    /** Oeffnet den GATT-Server und registriert HRS (`0x180D`), BAS (`0x180F`) und DIS (`0x180A`). */
    @SuppressLint("MissingPermission")
    fun starte(akkuProzent: Int = 100): Boolean {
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

            val hrService = BluetoothGattService(
                HR_SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            ).apply {
                addCharacteristic(hrChar)
                addCharacteristic(positionChar)
            }

            val akkuChar = BluetoothGattCharacteristic(
                AKKUSTAND_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ,
            ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        CCCD_UUID,
                        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
                    ),
                )
            }

            val akkuService = BluetoothGattService(
                AKKU_SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            ).apply {
                addCharacteristic(akkuChar)
            }

            val disService = BluetoothGattService(
                DIS_SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY,
            ).apply {
                addCharacteristic(
                    BluetoothGattCharacteristic(
                        HERSTELLER_NAME_UUID,
                        BluetoothGattCharacteristic.PROPERTY_READ,
                        BluetoothGattCharacteristic.PERMISSION_READ,
                    ),
                )
                addCharacteristic(
                    BluetoothGattCharacteristic(
                        MODELL_NUMMER_UUID,
                        BluetoothGattCharacteristic.PROPERTY_READ,
                        BluetoothGattCharacteristic.PERMISSION_READ,
                    ),
                )
                addCharacteristic(
                    BluetoothGattCharacteristic(
                        FIRMWARE_VERSION_UUID,
                        BluetoothGattCharacteristic.PROPERTY_READ,
                        BluetoothGattCharacteristic.PERMISSION_READ,
                    ),
                )
            }

            val adapterName = runCatching { adapter.name?.takeIf { it.isNotBlank() } }.getOrNull()

            synchronized(lock) {
                advertiser = bleAdvertiser
                gattServer = server
                pulsCharacteristic = hrChar
                akkuCharacteristic = akkuChar
                aktuellerAkkuProzent = akkuProzent.coerceIn(0, 100)
                eigenerAdapterName = adapterName
                versuchOhneScanResponse = false
                ausstehendeDienste.clear()
                ausstehendeDienste.addLast(akkuService)
                ausstehendeDienste.addLast(disService)
                laeuft = true
            }

            if (!server.addService(hrService)) {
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

    /** Sendet den kodierten Pulswert an alle aktuell abonnierten BLE-HR-Empfaenger. */
    @SuppressLint("MissingPermission")
    fun sendePuls(bpm: Int, kontakt: Boolean?) {
        val (server, characteristic, ziele) = synchronized(lock) {
            if (!laeuft) return
            val s = gattServer ?: return
            val c = pulsCharacteristic ?: return
            if (hrAbonnenten.isEmpty()) return
            Triple(s, c, hrAbonnenten.values.toList())
        }

        val nutzlast = kodierePulsMessung(bpm, kontakt)
        benachrichtige(server, characteristic, ziele, nutzlast)
    }

    /** Aktualisiert den Akkustand fuer Battery Service (`0x180F`) und benachrichtigt Abonnenten. */
    @SuppressLint("MissingPermission")
    fun sendeAkkuStand(prozent: Int, erzwingeSenden: Boolean = false) {
        val geklemmt = prozent.coerceIn(0, 100)
        val (server, characteristic, ziele) = synchronized(lock) {
            val geaendert = geklemmt != aktuellerAkkuProzent
            aktuellerAkkuProzent = geklemmt
            if (!laeuft || (!geaendert && !erzwingeSenden)) return
            val s = gattServer ?: return
            val c = akkuCharacteristic ?: return
            if (akkuAbonnenten.isEmpty()) return
            Triple(s, c, akkuAbonnenten.values.toList())
        }

        val nutzlast = BleGattHelpers.kodiereAkkustand(geklemmt)
        benachrichtige(server, characteristic, ziele, nutzlast)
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
            akkuCharacteristic = null
            advertisingAktiv = false
            advertisingSchnell = false
            ausstehendeDienste.clear()
            hrAbonnenten.clear()
            akkuAbonnenten.clear()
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
    private fun benachrichtige(
        server: BluetoothGattServer,
        characteristic: BluetoothGattCharacteristic,
        ziele: List<Abonnent>,
        nutzlast: ByteArray,
    ) {
        for (abo in ziele) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val rc = server.notifyCharacteristicChanged(abo.device, characteristic, abo.confirm, nutzlast)
                    if (rc == BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION) {
                        listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
                        return
                    }
                } else {
                    @Suppress("DEPRECATION")
                    characteristic.value = nutzlast
                    @Suppress("DEPRECATION")
                    server.notifyCharacteristicChanged(abo.device, characteristic, abo.confirm)
                }
            } catch (_: SecurityException) {
                listener.onFehler(FehlerTyp.KEINE_BERECHTIGUNG)
                return
            } catch (_: Exception) {
                // Einzelne abgebrochene Zustellung bricht den 1-Hz-Takt nicht ab.
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun aktualisiereAdvertisingFallsNoetig(erzwingeNeustart: Boolean) {
        val (sollWerben, schnell, warAktiv, warSchnell, mitScanResponse, adv) = synchronized(lock) {
            if (!laeuft) return
            val anzahl = hrAbonnenten.size
            val werben = BleGattHelpers.sollWerben(anzahl)
            val fast = BleGattHelpers.nutzeSchnellesAdvertising(anzahl)
            AdvertisingEntscheidung(
                sollWerben = werben,
                schnell = fast,
                warAktiv = advertisingAktiv,
                warSchnell = advertisingSchnell,
                mitScanResponse = !versuchOhneScanResponse,
                advertiser = advertiser,
            )
        }

        if (adv == null) return

        if (!sollWerben) {
            if (warAktiv) {
                synchronized(lock) { advertisingAktiv = false }
                runCatching { adv.stopAdvertising(advertiseCallback) }
            }
            return
        }

        if (erzwingeNeustart || !warAktiv || warSchnell != schnell) {
            starteAdvertising(mitScanResponse = mitScanResponse, schnell = schnell)
        }
    }

    private data class AdvertisingEntscheidung(
        val sollWerben: Boolean,
        val schnell: Boolean,
        val warAktiv: Boolean,
        val warSchnell: Boolean,
        val mitScanResponse: Boolean,
        val advertiser: BluetoothLeAdvertiser?,
    )

    @SuppressLint("MissingPermission")
    private fun starteAdvertising(mitScanResponse: Boolean, schnell: Boolean) {
        val (bleAdvertiser, warAktiv) = synchronized(lock) {
            if (!laeuft) return
            val adv = advertiser ?: return
            val aktiv = advertisingAktiv
            advertisingAktiv = false
            advertisingSchnell = schnell
            adv to aktiv
        }

        if (warAktiv) {
            runCatching { bleAdvertiser.stopAdvertising(advertiseCallback) }
        }

        val mode = if (schnell) {
            AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
        } else {
            AdvertiseSettings.ADVERTISE_MODE_BALANCED
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(mode)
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
        private val AKKU_SERVICE_UUID: UUID = UUID.fromString(BleUuids.DIENST_AKKU)
        private val AKKUSTAND_UUID: UUID = UUID.fromString(BleUuids.AKKUSTAND)
        private val DIS_SERVICE_UUID: UUID = UUID.fromString(BleUuids.DIENST_GERAETE_INFO)
        private val HERSTELLER_NAME_UUID: UUID = UUID.fromString(BleUuids.HERSTELLER_NAME)
        private val MODELL_NUMMER_UUID: UUID = UUID.fromString(BleUuids.MODELL_NUMMER)
        private val FIRMWARE_VERSION_UUID: UUID = UUID.fromString(BleUuids.FIRMWARE_VERSION)
        private val CCCD_UUID: UUID = UUID.fromString(BleUuids.CCCD)
    }
}

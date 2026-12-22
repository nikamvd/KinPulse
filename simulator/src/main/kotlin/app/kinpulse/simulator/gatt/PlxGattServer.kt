package app.kinpulse.simulator.gatt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattCharacteristic.PERMISSION_READ
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_INDICATE
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_NOTIFY
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_READ
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import app.kinpulse.protocol.GattUuids
import app.kinpulse.protocol.codec.toHex
import app.kinpulse.simulator.LogEntry
import app.kinpulse.simulator.SimulatorState
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private fun uuid(short: Int): UUID = UUID.fromString(GattUuids.toUuidString(short))

/**
 * GATT server exposing Pulse Oximeter (0x1822), Device Information (0x180A) and Battery (0x180F).
 * Permissions are requested by MainActivity before the service starts.
 */
@SuppressLint("MissingPermission")
class PlxGattServer(
    private val context: Context,
    private val featuresValue: () -> ByteArray,
    private val serial: () -> String,
    private val identity: Identity = Identity(),
    private val onDisconnected: () -> Unit = {},
) {
    data class Identity(
        val manufacturer: String = "KinPulse",
        val model: String = "PLX-SIM",
        val firmware: String = "0.1.0",
        var batteryPercent: Int = 82,
    )

    private val cccdUuid = uuid(GattUuids.CLIENT_CHARACTERISTIC_CONFIGURATION)
    private val continuousUuid = uuid(GattUuids.PLX_CONTINUOUS_MEASUREMENT)
    private val spotCheckUuid = uuid(GattUuids.PLX_SPOT_CHECK_MEASUREMENT)

    private lateinit var server: BluetoothGattServer
    private lateinit var continuousChar: BluetoothGattCharacteristic
    private lateinit var spotCheckChar: BluetoothGattCharacteristic

    private val connected = ConcurrentHashMap.newKeySet<BluetoothDevice>()
    /** device address → set of characteristic UUIDs with notify/indicate enabled */
    private val subscribed = ConcurrentHashMap<String, MutableSet<UUID>>()
    private val pendingServices = ArrayDeque<BluetoothGattService>()
    @Volatile private var indicationInFlight = false

    var requireEncryption = false

    fun open() {
        val manager = context.getSystemService(BluetoothManager::class.java)
        server = manager.openGattServer(context, callback)
        pendingServices += plxService()
        pendingServices += disService()
        pendingServices += batteryService()
        // Android requires adding services one at a time: next one is added in onServiceAdded.
        server.addService(pendingServices.removeFirst())
    }

    fun close() {
        connected.forEach { server.cancelConnection(it) }
        server.close()
        connected.clear(); subscribed.clear()
        publishState()
    }

    /** Sends 0x2A5F to every subscribed central. Returns how many received it. */
    fun notifyContinuous(value: ByteArray): Int = send(continuousChar, value, indicate = false)

    /** Indicates 0x2A5E; returns 0 if the previous indication hasn't been confirmed yet. */
    fun indicateSpotCheck(value: ByteArray): Int {
        if (indicationInFlight) return 0
        val n = send(spotCheckChar, value, indicate = true)
        if (n > 0) indicationInFlight = true
        return n
    }

    fun dropAllConnections() = connected.forEach { server.cancelConnection(it) }

    private fun send(ch: BluetoothGattCharacteristic, value: ByteArray, indicate: Boolean): Int {
        var n = 0
        for (d in connected) {
            if (subscribed[d.address]?.contains(ch.uuid) != true) continue
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(d, ch, indicate, value)
            } else {
                @Suppress("DEPRECATION") run { ch.value = value; server.notifyCharacteristicChanged(d, ch, indicate) }
            }
            n++
        }
        return n
    }

    // ------------------------------------------------------------ services

    private fun cccd(): BluetoothGattDescriptor {
        val perms = if (requireEncryption) {
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED
        } else {
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
        }
        return BluetoothGattDescriptor(cccdUuid, perms)
    }

    private fun plxService() = BluetoothGattService(uuid(GattUuids.PULSE_OXIMETER_SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        continuousChar = BluetoothGattCharacteristic(continuousUuid, PROPERTY_NOTIFY, 0).apply { addDescriptor(cccd()) }
        spotCheckChar = BluetoothGattCharacteristic(spotCheckUuid, PROPERTY_INDICATE, 0).apply { addDescriptor(cccd()) }
        addCharacteristic(spotCheckChar)
        addCharacteristic(continuousChar)
        addCharacteristic(BluetoothGattCharacteristic(uuid(GattUuids.PLX_FEATURES), PROPERTY_READ, PERMISSION_READ))
    }

    private fun disService() = BluetoothGattService(uuid(GattUuids.DEVICE_INFORMATION_SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        listOf(GattUuids.MANUFACTURER_NAME, GattUuids.MODEL_NUMBER, GattUuids.SERIAL_NUMBER, GattUuids.FIRMWARE_REVISION).forEach {
            addCharacteristic(BluetoothGattCharacteristic(uuid(it), PROPERTY_READ, PERMISSION_READ))
        }
    }

    private fun batteryService() = BluetoothGattService(uuid(GattUuids.BATTERY_SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        addCharacteristic(BluetoothGattCharacteristic(uuid(GattUuids.BATTERY_LEVEL), PROPERTY_READ or PROPERTY_NOTIFY, PERMISSION_READ).apply { addDescriptor(cccd()) })
    }

    private fun readValue(uuid: UUID): ByteArray? = when (uuid) {
        uuid(GattUuids.PLX_FEATURES) -> featuresValue()
        uuid(GattUuids.MANUFACTURER_NAME) -> identity.manufacturer.encodeToByteArray()
        uuid(GattUuids.MODEL_NUMBER) -> identity.model.encodeToByteArray()
        uuid(GattUuids.SERIAL_NUMBER) -> serial().encodeToByteArray()
        uuid(GattUuids.FIRMWARE_REVISION) -> identity.firmware.encodeToByteArray()
        uuid(GattUuids.BATTERY_LEVEL) -> byteArrayOf(identity.batteryPercent.toByte())
        else -> null
    }

    private fun publishState() {
        SimulatorState.centrals.value = connected.map { it.address }
        SimulatorState.subscriptions.value = subscribed.values.flatten().map { it.toString().substring(4, 8).uppercase() }.toSet()
    }

    // ------------------------------------------------------------ callbacks

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            SimulatorState.log(LogEntry.Kind.EVENT, "SERVICE ${service.uuid.toString().substring(4, 8).uppercase()} added (status $status)")
            pendingServices.removeFirstOrNull()?.let { server.addService(it) }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected += device
                SimulatorState.log(LogEntry.Kind.EVENT, "CONNECT ${device.address}")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected -= device; subscribed.remove(device.address)
                SimulatorState.log(LogEntry.Kind.EVENT, "DISCONNECT ${device.address} (status $status)")
                onDisconnected()
            }
            publishState()
        }

        override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, ch: BluetoothGattCharacteristic) {
            val value = readValue(ch.uuid)
            if (value == null) {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null); return
            }
            val slice = if (offset < value.size) value.copyOfRange(offset, value.size) else ByteArray(0)
            server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            SimulatorState.log(LogEntry.Kind.RX, "READ ${ch.uuid.toString().substring(4, 8).uppercase()} → ${value.toHex()}")
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            if (descriptor.uuid == cccdUuid) {
                val enabled = value.isNotEmpty() && (value[0].toInt() and 0x03) != 0
                val set = subscribed.getOrPut(device.address) { ConcurrentHashMap.newKeySet() }
                if (enabled) set += descriptor.characteristic.uuid else set -= descriptor.characteristic.uuid
                SimulatorState.log(LogEntry.Kind.RX, "CCCD ${descriptor.characteristic.uuid.toString().substring(4, 8).uppercase()} ← ${value.toHex()}")
                publishState()
            }
            if (responseNeeded) server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val on = subscribed[device.address]?.contains(descriptor.characteristic.uuid) == true
            val v = when {
                !on -> byteArrayOf(0, 0)
                descriptor.characteristic.uuid == spotCheckUuid -> byteArrayOf(2, 0)
                else -> byteArrayOf(1, 0)
            }
            server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, v)
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            if (indicationInFlight) {
                indicationInFlight = false
                SimulatorState.log(LogEntry.Kind.RX, "CONFIRM 2A5E (status $status)")
            }
        }
    }
}

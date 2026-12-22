package app.kinpulse.ble

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** A 16-bit SIG UUID or a full 128-bit UUID string, normalised to lowercase 128-bit form. */
data class BleUuid(val value: String) {
    companion object {
        fun of16(short: Int) = BleUuid("0000" + short.toString(16).padStart(4, '0') + "-0000-1000-8000-00805f9b34fb")
    }
}

data class Advertisement(
    val identifier: String,
    val name: String?,
    val rssi: Int,
    val serviceUuids: Set<BleUuid>,
    /** Manufacturer data for the company id the transport was created with, without the id itself. */
    val manufacturerData: ByteArray? = null,
)

/** Thrown by [BleTransport.scan] when the phone itself is the reason nothing can be found. */
class BleUnavailableException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason { TURNED_OFF, NOT_ALLOWED }
}

sealed interface LinkState {
    data object Connecting : LinkState
    data object Connected : LinkState
    data class Disconnected(val reason: String? = null) : LinkState
}

/**
 * Platform-neutral BLE central. Implementations: [FakeTransport] (tests, previews)
 * and KableTransport (Android/iOS, see KableTransport.kt).
 */
interface BleTransport {
    /** Emits repeatedly while a device is in range. Fails with [BleUnavailableException] if Bluetooth can't be used. */
    fun scan(serviceFilter: Set<BleUuid>): Flow<Advertisement>
    suspend fun connect(identifier: String): GattConnection
}

interface GattConnection {
    val state: StateFlow<LinkState>

    /** Services present on the peripheral after discovery. */
    suspend fun services(): Set<BleUuid>

    suspend fun read(service: BleUuid, characteristic: BleUuid): ByteArray

    /** Enables notifications/indications (CCCD) and emits each value received. */
    fun observe(service: BleUuid, characteristic: BleUuid): Flow<ByteArray>

    suspend fun write(service: BleUuid, characteristic: BleUuid, data: ByteArray, withResponse: Boolean = true)

    suspend fun close()
}

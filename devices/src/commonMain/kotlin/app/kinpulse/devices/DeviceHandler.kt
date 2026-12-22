package app.kinpulse.devices

import app.kinpulse.ble.BleUuid
import app.kinpulse.ble.GattConnection
import app.kinpulse.domain.Capability
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.DeviceInfo
import app.kinpulse.domain.DeviceType
import app.kinpulse.domain.Reading
import app.kinpulse.protocol.GattUuids
import kotlinx.coroutines.flow.Flow

/** What we learned about a device while configuring it. */
data class DeviceProfile(
    val info: DeviceInfo,
    val capabilities: Set<Capability>,
    val batteryPercent: Int?,
)

/**
 * One implementation per device type. Adding weight / BP / glucose in Phase 2 means
 * a new codec in :protocol plus a new DeviceHandler; nothing above this changes.
 */
interface DeviceHandler {
    val type: DeviceType
    val serviceUuid: BleUuid

    /** Reads features, Device Information and battery; must not enable notifications. */
    suspend fun configure(connection: GattConnection): DeviceProfile

    /** Subscribes to measurement characteristics and emits decoded, quality-tagged readings. */
    fun readings(connection: GattConnection, deviceId: DeviceId): Flow<Reading>
}

/** Shared helpers for the standard Device Information and Battery services. */
internal object StandardServices {
    private val DIS = BleUuid.of16(GattUuids.DEVICE_INFORMATION_SERVICE)
    private val BAS = BleUuid.of16(GattUuids.BATTERY_SERVICE)

    suspend fun readDeviceInfo(c: GattConnection, present: Set<BleUuid>): DeviceInfo {
        if (DIS !in present) return DeviceInfo()
        suspend fun str(id: Int): String? = runCatching {
            c.read(DIS, BleUuid.of16(id)).decodeToString().trimEnd('\u0000').trim().ifEmpty { null }
        }.getOrNull()
        return DeviceInfo(
            manufacturer = str(GattUuids.MANUFACTURER_NAME),
            model = str(GattUuids.MODEL_NUMBER),
            serial = str(GattUuids.SERIAL_NUMBER),
            firmware = str(GattUuids.FIRMWARE_REVISION),
        )
    }

    suspend fun readBattery(c: GattConnection, present: Set<BleUuid>): Int? {
        if (BAS !in present) return null
        return runCatching { c.read(BAS, BleUuid.of16(GattUuids.BATTERY_LEVEL)).firstOrNull()?.toInt()?.and(0xFF) }
            .getOrNull()?.takeIf { it in 0..100 }
    }
}

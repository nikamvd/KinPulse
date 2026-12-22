package app.kinpulse.devices.plx

import app.kinpulse.protocol.codec.BleDateTime
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * Bluetooth Date Time carries no time zone; devices use their own local clock,
 * so we interpret it in the phone's current zone.
 */
class KotlinxDeviceTimeConverter(
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) : DeviceTimeConverter {
    override fun toEpochMillis(dt: BleDateTime): Long? = runCatching {
        LocalDateTime(dt.year, dt.month, dt.day, dt.hours, dt.minutes, dt.seconds)
            .toInstant(zone())
            .toEpochMilliseconds()
    }.getOrNull()
}

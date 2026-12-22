package app.kinpulse.devices.plx

import app.kinpulse.ble.BleUuid
import app.kinpulse.ble.GattConnection
import app.kinpulse.devices.DeviceHandler
import app.kinpulse.devices.DeviceProfile
import app.kinpulse.devices.StandardServices
import app.kinpulse.domain.Capability
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.DeviceType
import app.kinpulse.domain.PulseOxReading
import app.kinpulse.domain.Reading
import app.kinpulse.domain.TimeSource
import app.kinpulse.protocol.GattUuids
import app.kinpulse.protocol.codec.BleDateTime
import app.kinpulse.protocol.codec.ProtocolParseException
import app.kinpulse.protocol.codec.SFloat
import app.kinpulse.protocol.codec.toHex
import app.kinpulse.protocol.plx.DeviceSensorStatus
import app.kinpulse.protocol.plx.MeasurementStatus
import app.kinpulse.protocol.plx.PlxCodec
import app.kinpulse.protocol.plx.PlxSupportedFeature
import app.kinpulse.protocol.plx.SpO2PR
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge

/** Converts a device-local Bluetooth Date Time to epoch millis (null if unknown/invalid). */
fun interface DeviceTimeConverter {
    fun toEpochMillis(dt: BleDateTime): Long?
}

/**
 * Pulse Oximeter Service (0x1822) handler.
 * @param clock epoch-millis clock, injectable for tests.
 * @param onParseError called with raw bytes when a packet cannot be decoded (logged, never crashes the stream).
 */
class PlxHandler(
    private val timeConverter: DeviceTimeConverter,
    private val clock: () -> Long,
    private val onParseError: (characteristic: Int, bytes: ByteArray, error: Throwable) -> Unit = { _, _, _ -> },
) : DeviceHandler {

    override val type = DeviceType.PULSE_OXIMETER
    override val serviceUuid = BleUuid.of16(GattUuids.PULSE_OXIMETER_SERVICE)

    private val featuresUuid = BleUuid.of16(GattUuids.PLX_FEATURES)
    private val continuousUuid = BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT)
    private val spotCheckUuid = BleUuid.of16(GattUuids.PLX_SPOT_CHECK_MEASUREMENT)

    override suspend fun configure(connection: GattConnection): DeviceProfile {
        val present = connection.services()
        val features = PlxCodec.decodeFeatures(connection.read(serviceUuid, featuresUuid))
        val caps = buildSet {
            // Which measurement characteristics exist is not in Features; assume both and let
            // observe() fail gracefully if one is missing. Refine with characteristic discovery later.
            add(Capability.CONTINUOUS); add(Capability.SPOT_CHECK)
            if (PlxSupportedFeature.PULSE_AMPLITUDE_INDEX in features.supported) add(Capability.PERFUSION_INDEX)
            if (PlxSupportedFeature.MEASUREMENT_STATUS in features.supported) add(Capability.MEASUREMENT_STATUS)
            if (PlxSupportedFeature.DEVICE_AND_SENSOR_STATUS in features.supported) add(Capability.SENSOR_STATUS)
            if (PlxSupportedFeature.SPOT_CHECK_MEASUREMENT_STORAGE in features.supported) add(Capability.STORED_RECORDS)
            if (PlxSupportedFeature.SPOT_CHECK_TIMESTAMP in features.supported) add(Capability.TIMESTAMP)
        }
        return DeviceProfile(
            info = StandardServices.readDeviceInfo(connection, present),
            capabilities = caps,
            batteryPercent = StandardServices.readBattery(connection, present),
        )
    }

    override fun readings(connection: GattConnection, deviceId: DeviceId): Flow<Reading> = merge(
        connection.observe(serviceUuid, continuousUuid).mapNotNull { bytes ->
            decodeOrReport(GattUuids.PLX_CONTINUOUS_MEASUREMENT, bytes) { continuousToReading(deviceId, it) }
        },
        connection.observe(serviceUuid, spotCheckUuid).mapNotNull { bytes ->
            decodeOrReport(GattUuids.PLX_SPOT_CHECK_MEASUREMENT, bytes) { spotCheckToReading(deviceId, it) }
        },
    )

    private inline fun decodeOrReport(characteristic: Int, bytes: ByteArray, block: (ByteArray) -> Reading): Reading? =
        try {
            block(bytes)
        } catch (e: ProtocolParseException) {
            onParseError(characteristic, bytes, e); null
        }

    internal fun continuousToReading(deviceId: DeviceId, bytes: ByteArray): PulseOxReading {
        val m = PlxCodec.decodeContinuous(bytes)
        val now = clock()
        return build(deviceId, bytes, PulseOxReading.Kind.CONTINUOUS, m.normal, m.measurementStatus,
            m.deviceSensorStatus, m.pulseAmplitudeIndex, measuredAt = now, receivedAt = now, timeSource = TimeSource.RECEIVED)
    }

    internal fun spotCheckToReading(deviceId: DeviceId, bytes: ByteArray): PulseOxReading {
        val m = PlxCodec.decodeSpotCheck(bytes)
        val now = clock()
        val deviceTime = m.timestamp?.takeIf { it.isKnown && !m.deviceClockNotSet }?.let(timeConverter::toEpochMillis)
        val timeSource = when {
            deviceTime != null -> TimeSource.DEVICE
            m.deviceClockNotSet -> TimeSource.DEVICE_CLOCK_NOT_SET
            else -> TimeSource.RECEIVED
        }
        val stored = m.measurementStatus?.contains(MeasurementStatus.DATA_FROM_MEASUREMENT_STORAGE) == true
        return build(deviceId, bytes,
            if (stored) PulseOxReading.Kind.STORED_SPOT_CHECK else PulseOxReading.Kind.SPOT_CHECK,
            m.value, m.measurementStatus, m.deviceSensorStatus, m.pulseAmplitudeIndex,
            measuredAt = deviceTime ?: now, receivedAt = now, timeSource = timeSource)
    }

    private fun build(
        deviceId: DeviceId, bytes: ByteArray, kind: PulseOxReading.Kind, v: SpO2PR,
        ms: Set<MeasurementStatus>?, dss: Set<DeviceSensorStatus>?, pai: SFloat?,
        measuredAt: Long, receivedAt: Long, timeSource: TimeSource,
    ): PulseOxReading {
        val spo2 = v.spo2.toDoubleOrNull()
        val pulse = v.pulseRate.toDoubleOrNull()
        val anyInfinity = listOf(v.spo2, v.pulseRate).any {
            it.kind == SFloat.Kind.POSITIVE_INFINITY || it.kind == SFloat.Kind.NEGATIVE_INFINITY
        }
        val signal = PlxQualityRules.signalState(ms, dss, v.spo2, v.pulseRate)
        return PulseOxReading(
            deviceId = deviceId,
            measuredAtMillis = measuredAt,
            receivedAtMillis = receivedAt,
            timeSource = timeSource,
            quality = PlxQualityRules.quality(ms, signal, spo2, pulse, anyInfinity),
            rawHex = bytes.toHex(),
            kind = kind,
            signal = signal,
            spo2Percent = spo2,
            pulseRateBpm = pulse,
            perfusionIndexPercent = pai?.toDoubleOrNull(),
            measurementStatusBits = ms.orEmpty().fold(0) { a, f -> a or (1 shl f.bit) },
            sensorStatusBits = dss.orEmpty().fold(0) { a, f -> a or (1 shl f.bit) },
            storable = PlxQualityRules.storable(ms, spo2, pulse),
        )
    }
}

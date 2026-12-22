package app.kinpulse.domain

/** Platform BLE identifier: MAC address on Android, peripheral UUID on iOS (per phone). */
data class DeviceId(val value: String)

/** A person whose readings are tracked (the "kin" in KinPulse). */
data class Person(val id: Long, val displayName: String, val isSelf: Boolean)

enum class DeviceType { PULSE_OXIMETER, WEIGHT_SCALE, BLOOD_PRESSURE, GLUCOSE_METER }

data class DeviceInfo(
    val manufacturer: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val firmware: String? = null,
)

data class Device(
    val id: DeviceId,
    val personId: Long,
    val type: DeviceType,
    val displayName: String,
    val info: DeviceInfo,
    val capabilities: Set<Capability>,
    val pairedAtMillis: Long,
    val lastSeenAtMillis: Long? = null,
    val batteryPercent: Int? = null,
)

enum class Capability { CONTINUOUS, SPOT_CHECK, PERFUSION_INDEX, MEASUREMENT_STATUS, SENSOR_STATUS, STORED_RECORDS, TIMESTAMP }

/** Data quality assigned by the quality rules (DESIGN.md §9). */
enum class Quality { VALID, PROVISIONAL, QUESTIONABLE, SIMULATED }

/** Where [Reading.measuredAtMillis] came from. */
enum class TimeSource { DEVICE, DEVICE_CLOCK_NOT_SET, RECEIVED }

/**
 * What the live UI (the orb) should show. Encodes signal/connection state only,
 * never a judgement of the value (DESIGN.md §13, design-tokens.md §3).
 */
enum class SignalState { STEADY, MEASURING, WEAK, NO_FINGER, DEVICE_ERROR }

sealed interface Reading {
    val deviceId: DeviceId
    val measuredAtMillis: Long
    val receivedAtMillis: Long
    val timeSource: TimeSource
    val quality: Quality
    val rawHex: String
}

data class PulseOxReading(
    override val deviceId: DeviceId,
    override val measuredAtMillis: Long,
    override val receivedAtMillis: Long,
    override val timeSource: TimeSource,
    override val quality: Quality,
    override val rawHex: String,
    val kind: Kind,
    val signal: SignalState,
    val spo2Percent: Double?,
    val pulseRateBpm: Double?,
    val perfusionIndexPercent: Double?,
    /** Raw PLX status bitfields, kept for diagnostics and future rules. */
    val measurementStatusBits: Int,
    val sensorStatusBits: Int,
    /** False when the rules say this sample must not be persisted (unavailable, invalid, calibrating). */
    val storable: Boolean,
) : Reading {
    enum class Kind { CONTINUOUS, SPOT_CHECK, STORED_SPOT_CHECK }
}

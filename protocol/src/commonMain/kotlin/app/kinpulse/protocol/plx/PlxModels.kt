package app.kinpulse.protocol.plx

import app.kinpulse.protocol.codec.BleDateTime
import app.kinpulse.protocol.codec.SFloat

/** Bit-flag enums carry their bit position so encode/decode stay table-driven. */
interface BitFlag {
    val bit: Int
}

internal fun <E> decodeBits(raw: Int, entries: List<E>): Set<E> where E : Enum<E>, E : BitFlag =
    entries.filterTo(LinkedHashSet()) { raw and (1 shl it.bit) != 0 }

internal fun encodeBits(flags: Collection<BitFlag>): Int =
    flags.fold(0) { acc, f -> acc or (1 shl f.bit) }

/** PLX Measurement Status (uint16). Bits 0–4 are reserved. */
enum class MeasurementStatus(override val bit: Int) : BitFlag {
    MEASUREMENT_ONGOING(5),
    EARLY_ESTIMATED_DATA(6),
    VALIDATED_DATA(7),
    FULLY_QUALIFIED_DATA(8),
    DATA_FROM_MEASUREMENT_STORAGE(9),
    DATA_FOR_DEMONSTRATION(10),
    DATA_FOR_TESTING(11),
    CALIBRATION_ONGOING(12),
    MEASUREMENT_UNAVAILABLE(13),
    QUESTIONABLE_MEASUREMENT_DETECTED(14),
    INVALID_MEASUREMENT_DETECTED(15),
}

/** PLX Device and Sensor Status (uint24). Bits 16–23 are reserved. */
enum class DeviceSensorStatus(override val bit: Int) : BitFlag {
    EXTENDED_DISPLAY_UPDATE_ONGOING(0),
    EQUIPMENT_MALFUNCTION_DETECTED(1),
    SIGNAL_PROCESSING_IRREGULARITY_DETECTED(2),
    INADEQUATE_SIGNAL_DETECTED(3),
    POOR_SIGNAL_DETECTED(4),
    LOW_PERFUSION_DETECTED(5),
    ERRATIC_SIGNAL_DETECTED(6),
    NONPULSATILE_SIGNAL_DETECTED(7),
    QUESTIONABLE_PULSE_DETECTED(8),
    SIGNAL_ANALYSIS_ONGOING(9),
    SENSOR_INTERFERENCE_DETECTED(10),
    SENSOR_UNCONNECTED_TO_USER(11),
    UNKNOWN_SENSOR_CONNECTED(12),
    SENSOR_DISPLACED(13),
    SENSOR_MALFUNCTIONING(14),
    SENSOR_DISCONNECTED(15),
}

/** PLX Features → Supported Features (uint16). */
enum class PlxSupportedFeature(override val bit: Int) : BitFlag {
    MEASUREMENT_STATUS(0),
    DEVICE_AND_SENSOR_STATUS(1),
    SPOT_CHECK_MEASUREMENT_STORAGE(2),
    SPOT_CHECK_TIMESTAMP(3),
    SPO2PR_FAST(4),
    SPO2PR_SLOW(5),
    PULSE_AMPLITUDE_INDEX(6),
    MULTIPLE_BONDS(7),
}

/** An SpO₂ (%) + pulse rate (bpm) pair. */
data class SpO2PR(val spo2: SFloat, val pulseRate: SFloat) {
    companion object {
        fun of(spo2: Double, pulseRate: Double) = SpO2PR(SFloat.fromDouble(spo2), SFloat.fromDouble(pulseRate))
        val UNAVAILABLE = SpO2PR(SFloat.NAN, SFloat.NAN)
    }
}

/** 0x2A5F PLX Continuous Measurement (notified, typically 1 Hz). */
data class PlxContinuousMeasurement(
    val normal: SpO2PR,
    val fast: SpO2PR? = null,
    val slow: SpO2PR? = null,
    val measurementStatus: Set<MeasurementStatus>? = null,
    val deviceSensorStatus: Set<DeviceSensorStatus>? = null,
    val pulseAmplitudeIndex: SFloat? = null,
)

/** 0x2A5E PLX Spot-Check Measurement (indicated). */
data class PlxSpotCheckMeasurement(
    val value: SpO2PR,
    val timestamp: BleDateTime? = null,
    val measurementStatus: Set<MeasurementStatus>? = null,
    val deviceSensorStatus: Set<DeviceSensorStatus>? = null,
    val pulseAmplitudeIndex: SFloat? = null,
    val deviceClockNotSet: Boolean = false,
)

/** 0x2A60 PLX Features (read). */
data class PlxFeatures(
    val supported: Set<PlxSupportedFeature>,
    val measurementStatusSupport: Set<MeasurementStatus>? = null,
    val deviceSensorStatusSupport: Set<DeviceSensorStatus>? = null,
)

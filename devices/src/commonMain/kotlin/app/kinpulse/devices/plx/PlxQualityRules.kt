package app.kinpulse.devices.plx

import app.kinpulse.domain.Quality
import app.kinpulse.domain.SignalState
import app.kinpulse.protocol.codec.SFloat
import app.kinpulse.protocol.plx.DeviceSensorStatus
import app.kinpulse.protocol.plx.DeviceSensorStatus.*
import app.kinpulse.protocol.plx.MeasurementStatus
import app.kinpulse.protocol.plx.MeasurementStatus.*

/**
 * Data-quality rules for pulse oximetry (DESIGN.md §9, design-tokens.md §3).
 * Pure functions: no I/O, fully unit-tested.
 */
object PlxQualityRules {

    val SPO2_PLAUSIBLE = 50.0..100.0
    val PULSE_PLAUSIBLE = 25.0..250.0

    private val DEVICE_ERROR_SENSOR = setOf(EQUIPMENT_MALFUNCTION_DETECTED, SENSOR_MALFUNCTIONING, UNKNOWN_SENSOR_CONNECTED)
    private val NO_FINGER_SENSOR = setOf(SENSOR_UNCONNECTED_TO_USER, SENSOR_DISPLACED, SENSOR_DISCONNECTED)
    private val MEASURING_STATUS = setOf(MEASUREMENT_ONGOING, EARLY_ESTIMATED_DATA, CALIBRATION_ONGOING)
    private val WEAK_SENSOR = setOf(
        SIGNAL_PROCESSING_IRREGULARITY_DETECTED, INADEQUATE_SIGNAL_DETECTED, POOR_SIGNAL_DETECTED,
        LOW_PERFUSION_DETECTED, ERRATIC_SIGNAL_DETECTED, NONPULSATILE_SIGNAL_DETECTED,
        QUESTIONABLE_PULSE_DETECTED, SENSOR_INTERFERENCE_DETECTED,
    )

    /** What the orb shows. Priority: error > no finger > measuring > weak > steady. */
    fun signalState(
        ms: Set<MeasurementStatus>?,
        dss: Set<DeviceSensorStatus>?,
        spo2: SFloat,
        pulse: SFloat,
    ): SignalState {
        val m = ms.orEmpty()
        val d = dss.orEmpty()
        return when {
            INVALID_MEASUREMENT_DETECTED in m || d.any { it in DEVICE_ERROR_SENSOR } -> SignalState.DEVICE_ERROR
            MEASUREMENT_UNAVAILABLE in m || d.any { it in NO_FINGER_SENSOR } -> SignalState.NO_FINGER
            m.any { it in MEASURING_STATUS } || SIGNAL_ANALYSIS_ONGOING in d -> SignalState.MEASURING
            !spo2.isNumber || !pulse.isNumber -> SignalState.NO_FINGER
            QUESTIONABLE_MEASUREMENT_DETECTED in m || d.any { it in WEAK_SENSOR } -> SignalState.WEAK
            else -> SignalState.STEADY
        }
    }

    fun quality(
        ms: Set<MeasurementStatus>?,
        signal: SignalState,
        spo2: Double?,
        pulse: Double?,
        anyInfinity: Boolean,
    ): Quality {
        val m = ms.orEmpty()
        return when {
            DATA_FOR_TESTING in m || DATA_FOR_DEMONSTRATION in m -> Quality.SIMULATED
            anyInfinity -> Quality.QUESTIONABLE
            spo2 != null && spo2 !in SPO2_PLAUSIBLE -> Quality.QUESTIONABLE
            pulse != null && pulse !in PULSE_PLAUSIBLE -> Quality.QUESTIONABLE
            QUESTIONABLE_MEASUREMENT_DETECTED in m || signal == SignalState.WEAK -> Quality.QUESTIONABLE
            EARLY_ESTIMATED_DATA in m -> Quality.PROVISIONAL
            else -> Quality.VALID
        }
    }

    /** Unavailable, invalid, calibrating or value-less samples are shown live but never stored. */
    fun storable(ms: Set<MeasurementStatus>?, spo2: Double?, pulse: Double?): Boolean {
        val m = ms.orEmpty()
        if (MEASUREMENT_UNAVAILABLE in m || INVALID_MEASUREMENT_DETECTED in m || CALIBRATION_ONGOING in m) return false
        return spo2 != null && pulse != null
    }
}

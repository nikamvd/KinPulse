package app.kinpulse.simulator.scenario

import app.kinpulse.protocol.codec.BleDateTime
import app.kinpulse.protocol.codec.SFloat
import app.kinpulse.protocol.plx.DeviceSensorStatus
import app.kinpulse.protocol.plx.DeviceSensorStatus.*
import app.kinpulse.protocol.plx.MeasurementStatus
import app.kinpulse.protocol.plx.MeasurementStatus.*
import app.kinpulse.protocol.plx.PlxContinuousMeasurement
import app.kinpulse.protocol.plx.PlxFeatures
import app.kinpulse.protocol.plx.PlxSpotCheckMeasurement
import app.kinpulse.protocol.plx.PlxSupportedFeature
import app.kinpulse.protocol.plx.SpO2PR
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Built-in scenarios (DESIGN.md §10.4). */
enum class Scenario(val label: String) {
    HEALTHY("Healthy"),
    DESATURATION("Desaturation"),
    TACHYCARDIA("Tachy"),
    BRADYCARDIA("Brady"),
    LOW_PERFUSION("Low perfusion"),
    MOTION("Motion"),
    FINGER_OUT("Finger out"),
    WARM_UP("Warm-up"),
    MANUAL("Manual"),
}

/** Values and flags used by the MANUAL scenario (sliders/checkboxes in the UI). */
data class ManualValues(
    val spo2: Double = 92.0,
    val pulse: Double = 110.0,
    val perfusion: Double = 0.4,
    val noise: Double = 1.0,
    val measurementStatus: Set<MeasurementStatus> = emptySet(),
    val deviceSensorStatus: Set<DeviceSensorStatus> = emptySet(),
)

data class SimConfig(
    val markAsTesting: Boolean = true,          // MS bit 11 — app shows "Simulated"
    val deviceClockNotSet: Boolean = false,
    val reportFastSlow: Boolean = false,
    val reportPai: Boolean = true,
)

/** One generated sample: the wire model plus plain numbers for the simulator UI. */
data class Sample(
    val measurement: PlxContinuousMeasurement,
    val spo2: Double?,
    val pulse: Double?,
    val perfusion: Double?,
)

/**
 * Deterministic-ish signal generator: value(t) = baseline + drift(t) + noise + scenario overlay.
 * Pure Kotlin (no Android), so it's unit-testable.
 */
class ScenarioEngine(seed: Int = 7) {
    private val random = Random(seed)
    private var scenarioStartSec = 0.0
    var scenario: Scenario = Scenario.HEALTHY
        private set

    fun switchTo(s: Scenario, nowSec: Double) {
        scenario = s
        scenarioStartSec = nowSec
    }

    private fun noise(sigma: Double) = (random.nextDouble() * 2 - 1) * sigma

    fun tick(nowSec: Double, config: SimConfig, manual: ManualValues = ManualValues()): Sample {
        val t = nowSec - scenarioStartSec
        var spo2: Double? = 98.0 + noise(0.6)
        var pulse: Double? = 68.0 + 4 * sin(2 * PI * t / 20) + noise(1.5)
        var pai: Double? = 3.5 + noise(0.4)
        val ms = mutableSetOf<MeasurementStatus>()
        val dss = mutableSetOf<DeviceSensorStatus>()

        when (scenario) {
            Scenario.HEALTHY -> ms += VALIDATED_DATA
            Scenario.DESATURATION -> {
                val c = t % 120
                spo2 = when {
                    c < 20 -> 97.0
                    c < 50 -> 97.0 - (c - 20) / 30 * 13      // 97 → 84 over 30 s
                    c < 110 -> 84.0 + (c - 50) / 60 * 13     // recover over 60 s
                    else -> 97.0
                } + noise(0.5)
                ms += VALIDATED_DATA
            }
            Scenario.TACHYCARDIA -> { pulse = minOf(75 + t * 2, 130.0) + noise(3.0); ms += VALIDATED_DATA }
            Scenario.BRADYCARDIA -> { pulse = 46.0 + noise(2.5); ms += VALIDATED_DATA }
            Scenario.LOW_PERFUSION -> {
                pai = 0.3 + noise(0.1)
                dss += LOW_PERFUSION_DETECTED
                if (t.toInt() % 5 == 0) ms += QUESTIONABLE_MEASUREMENT_DETECTED
            }
            Scenario.MOTION -> {
                spo2 = spo2!! + noise(4.0); pulse = pulse!! + noise(18.0)
                dss += ERRATIC_SIGNAL_DETECTED; dss += SENSOR_INTERFERENCE_DETECTED
                if (random.nextBoolean()) ms += QUESTIONABLE_MEASUREMENT_DETECTED
            }
            Scenario.FINGER_OUT -> {
                spo2 = null; pulse = null; pai = null
                ms += MEASUREMENT_UNAVAILABLE; dss += SENSOR_UNCONNECTED_TO_USER
            }
            Scenario.WARM_UP -> if (t < 8) { ms += MEASUREMENT_ONGOING; ms += EARLY_ESTIMATED_DATA } else ms += VALIDATED_DATA
            Scenario.MANUAL -> {
                spo2 = manual.spo2 + noise(manual.noise * 0.5)
                pulse = manual.pulse + noise(manual.noise)
                pai = manual.perfusion
                ms += manual.measurementStatus; dss += manual.deviceSensorStatus
            }
        }

        if (config.markAsTesting) ms += DATA_FOR_TESTING
        val sRounded = spo2?.coerceIn(0.0, 100.0)?.roundToInt()?.toDouble()
        val pRounded = pulse?.coerceIn(0.0, 300.0)?.roundToInt()?.toDouble()
        val aRounded = pai?.coerceAtLeast(0.0)?.let { (it * 10).roundToInt() / 10.0 }

        fun pair(s: Double?, p: Double?) = SpO2PR(s?.let(SFloat::fromDouble) ?: SFloat.NAN, p?.let(SFloat::fromDouble) ?: SFloat.NAN)
        val normal = pair(sRounded, pRounded)
        val m = PlxContinuousMeasurement(
            normal = normal,
            fast = if (config.reportFastSlow) normal else null,
            slow = if (config.reportFastSlow) normal else null,
            measurementStatus = ms,
            deviceSensorStatus = dss,
            pulseAmplitudeIndex = if (config.reportPai) (aRounded?.let(SFloat::fromDouble) ?: SFloat.NAN) else null,
        )
        return Sample(m, sRounded, pRounded, aRounded)
    }

    /** Builds a spot-check from the latest sample (indicated on 0x2A5E). */
    fun spotCheck(last: Sample, timestamp: BleDateTime?, config: SimConfig): PlxSpotCheckMeasurement =
        PlxSpotCheckMeasurement(
            value = last.measurement.normal,
            timestamp = if (config.deviceClockNotSet) null else timestamp,
            measurementStatus = last.measurement.measurementStatus,
            deviceSensorStatus = last.measurement.deviceSensorStatus,
            pulseAmplitudeIndex = last.measurement.pulseAmplitudeIndex,
            deviceClockNotSet = config.deviceClockNotSet,
        )

    companion object {
        /** PLX Features advertised by the simulator (0x2A60). */
        fun features(config: SimConfig) = PlxFeatures(
            supported = buildSet {
                add(PlxSupportedFeature.MEASUREMENT_STATUS)
                add(PlxSupportedFeature.DEVICE_AND_SENSOR_STATUS)
                add(PlxSupportedFeature.SPOT_CHECK_TIMESTAMP)
                if (config.reportPai) add(PlxSupportedFeature.PULSE_AMPLITUDE_INDEX)
                if (config.reportFastSlow) { add(PlxSupportedFeature.SPO2PR_FAST); add(PlxSupportedFeature.SPO2PR_SLOW) }
            },
            measurementStatusSupport = MeasurementStatus.entries.toSet(),
            deviceSensorStatusSupport = DeviceSensorStatus.entries.toSet(),
        )
    }
}

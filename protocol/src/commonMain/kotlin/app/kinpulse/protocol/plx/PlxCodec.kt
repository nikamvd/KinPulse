package app.kinpulse.protocol.plx

import app.kinpulse.protocol.codec.BleDateTime
import app.kinpulse.protocol.codec.ByteReader
import app.kinpulse.protocol.codec.ByteWriter
import app.kinpulse.protocol.codec.ProtocolParseException

/**
 * Encoder/decoder for the Bluetooth SIG Pulse Oximeter Service (0x1822).
 *
 * Decoding is strict about missing bytes (throws [ProtocolParseException]) and lenient
 * about trailing bytes (ignored, for forward compatibility). Reserved flag bits are ignored.
 *
 * NOTE: bit layouts follow PLXS 1.0.1; re-verify against the spec PDF (errata 23224) — DESIGN.md §16.
 */
object PlxCodec {

    // ---- Continuous (0x2A5F) flags
    private const val C_FAST = 1 shl 0
    private const val C_SLOW = 1 shl 1
    private const val C_MEASUREMENT_STATUS = 1 shl 2
    private const val C_DEVICE_SENSOR_STATUS = 1 shl 3
    private const val C_PAI = 1 shl 4

    // ---- Spot-check (0x2A5E) flags
    private const val S_TIMESTAMP = 1 shl 0
    private const val S_MEASUREMENT_STATUS = 1 shl 1
    private const val S_DEVICE_SENSOR_STATUS = 1 shl 2
    private const val S_PAI = 1 shl 3
    private const val S_CLOCK_NOT_SET = 1 shl 4

    private val MS = MeasurementStatus.entries
    private val DSS = DeviceSensorStatus.entries
    private val FEATURES = PlxSupportedFeature.entries

    private fun ByteReader.spo2pr(label: String) = SpO2PR(sfloat("$label.spo2"), sfloat("$label.pulseRate"))
    private fun ByteWriter.spo2pr(v: SpO2PR) = sfloat(v.spo2).sfloat(v.pulseRate)

    // ------------------------------------------------------------------ continuous

    fun decodeContinuous(bytes: ByteArray): PlxContinuousMeasurement {
        val r = ByteReader(bytes)
        val flags = r.u8("flags")
        val normal = r.spo2pr("normal")
        val fast = if (flags and C_FAST != 0) r.spo2pr("fast") else null
        val slow = if (flags and C_SLOW != 0) r.spo2pr("slow") else null
        val ms = if (flags and C_MEASUREMENT_STATUS != 0) decodeBits(r.u16("measurementStatus"), MS) else null
        val dss = if (flags and C_DEVICE_SENSOR_STATUS != 0) decodeBits(r.u24("deviceSensorStatus"), DSS) else null
        val pai = if (flags and C_PAI != 0) r.sfloat("pulseAmplitudeIndex") else null
        return PlxContinuousMeasurement(normal, fast, slow, ms, dss, pai)
    }

    fun encodeContinuous(m: PlxContinuousMeasurement): ByteArray {
        var flags = 0
        if (m.fast != null) flags = flags or C_FAST
        if (m.slow != null) flags = flags or C_SLOW
        if (m.measurementStatus != null) flags = flags or C_MEASUREMENT_STATUS
        if (m.deviceSensorStatus != null) flags = flags or C_DEVICE_SENSOR_STATUS
        if (m.pulseAmplitudeIndex != null) flags = flags or C_PAI
        val w = ByteWriter().u8(flags).spo2pr(m.normal)
        m.fast?.let { w.spo2pr(it) }
        m.slow?.let { w.spo2pr(it) }
        m.measurementStatus?.let { w.u16(encodeBits(it)) }
        m.deviceSensorStatus?.let { w.u24(encodeBits(it)) }
        m.pulseAmplitudeIndex?.let { w.sfloat(it) }
        return w.toByteArray()
    }

    // ------------------------------------------------------------------ spot-check

    fun decodeSpotCheck(bytes: ByteArray): PlxSpotCheckMeasurement {
        val r = ByteReader(bytes)
        val flags = r.u8("flags")
        val value = r.spo2pr("spotCheck")
        val ts = if (flags and S_TIMESTAMP != 0) BleDateTime.read(r) else null
        val ms = if (flags and S_MEASUREMENT_STATUS != 0) decodeBits(r.u16("measurementStatus"), MS) else null
        val dss = if (flags and S_DEVICE_SENSOR_STATUS != 0) decodeBits(r.u24("deviceSensorStatus"), DSS) else null
        val pai = if (flags and S_PAI != 0) r.sfloat("pulseAmplitudeIndex") else null
        return PlxSpotCheckMeasurement(value, ts, ms, dss, pai, deviceClockNotSet = flags and S_CLOCK_NOT_SET != 0)
    }

    fun encodeSpotCheck(m: PlxSpotCheckMeasurement): ByteArray {
        var flags = 0
        if (m.timestamp != null) flags = flags or S_TIMESTAMP
        if (m.measurementStatus != null) flags = flags or S_MEASUREMENT_STATUS
        if (m.deviceSensorStatus != null) flags = flags or S_DEVICE_SENSOR_STATUS
        if (m.pulseAmplitudeIndex != null) flags = flags or S_PAI
        if (m.deviceClockNotSet) flags = flags or S_CLOCK_NOT_SET
        val w = ByteWriter().u8(flags).spo2pr(m.value)
        m.timestamp?.write(w)
        m.measurementStatus?.let { w.u16(encodeBits(it)) }
        m.deviceSensorStatus?.let { w.u24(encodeBits(it)) }
        m.pulseAmplitudeIndex?.let { w.sfloat(it) }
        return w.toByteArray()
    }

    // ------------------------------------------------------------------ features

    fun decodeFeatures(bytes: ByteArray): PlxFeatures {
        val r = ByteReader(bytes)
        val supported = decodeBits(r.u16("supportedFeatures"), FEATURES)
        val ms = if (PlxSupportedFeature.MEASUREMENT_STATUS in supported) decodeBits(r.u16("measurementStatusSupport"), MS) else null
        val dss = if (PlxSupportedFeature.DEVICE_AND_SENSOR_STATUS in supported) decodeBits(r.u24("deviceSensorStatusSupport"), DSS) else null
        return PlxFeatures(supported, ms, dss)
    }

    fun encodeFeatures(f: PlxFeatures): ByteArray {
        val w = ByteWriter().u16(encodeBits(f.supported))
        if (PlxSupportedFeature.MEASUREMENT_STATUS in f.supported) w.u16(encodeBits(f.measurementStatusSupport.orEmpty()))
        if (PlxSupportedFeature.DEVICE_AND_SENSOR_STATUS in f.supported) w.u24(encodeBits(f.deviceSensorStatusSupport.orEmpty()))
        return w.toByteArray()
    }
}

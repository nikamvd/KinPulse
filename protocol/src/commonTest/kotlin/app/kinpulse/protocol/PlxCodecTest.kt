package app.kinpulse.protocol

import app.kinpulse.protocol.codec.BleDateTime
import app.kinpulse.protocol.codec.ProtocolParseException
import app.kinpulse.protocol.codec.SFloat
import app.kinpulse.protocol.codec.hexToBytes
import app.kinpulse.protocol.codec.toHex
import app.kinpulse.protocol.plx.DeviceSensorStatus
import app.kinpulse.protocol.plx.MeasurementStatus
import app.kinpulse.protocol.plx.PlxCodec
import app.kinpulse.protocol.plx.PlxContinuousMeasurement
import app.kinpulse.protocol.plx.PlxFeatures
import app.kinpulse.protocol.plx.PlxSpotCheckMeasurement
import app.kinpulse.protocol.plx.PlxSupportedFeature
import app.kinpulse.protocol.plx.SpO2PR
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hand-built vectors from DESIGN.md §5.8. Decoder tests use literal bytes,
 * not bytes produced by our own encoder, to avoid "shared codec, shared bug".
 */
class PlxCodecTest {

    // ------------------------------------------------------------ continuous

    @Test fun continuousMinimal() {
        val m = PlxCodec.decodeContinuous(hexToBytes("00 62 00 48 00"))
        assertEquals(98.0, m.normal.spo2.toDoubleOrNull())
        assertEquals(72.0, m.normal.pulseRate.toDoubleOrNull())
        assertNull(m.fast); assertNull(m.slow)
        assertNull(m.measurementStatus); assertNull(m.deviceSensorStatus); assertNull(m.pulseAmplitudeIndex)
    }

    @Test fun continuousWithStatusTestingFlag() {
        val m = PlxCodec.decodeContinuous(hexToBytes("0C 62 00 48 00 00 08 00 00 00"))
        assertEquals(setOf(MeasurementStatus.DATA_FOR_TESTING), m.measurementStatus)
        assertEquals(emptySet<DeviceSensorStatus>(), m.deviceSensorStatus)
    }

    @Test fun continuousWithPai() {
        val m = PlxCodec.decodeContinuous(hexToBytes("1C 62 00 48 00 00 08 00 00 00 23 F0"))
        assertEquals(3.5, m.pulseAmplitudeIndex!!.toDoubleOrNull()!!, 1e-9)
    }

    @Test fun continuousUnavailable() {
        val m = PlxCodec.decodeContinuous(hexToBytes("04 FF 07 FF 07 00 20"))
        assertNull(m.normal.spo2.toDoubleOrNull())
        assertNull(m.normal.pulseRate.toDoubleOrNull())
        assertEquals(setOf(MeasurementStatus.MEASUREMENT_UNAVAILABLE), m.measurementStatus)
    }

    @Test fun continuousFastAndSlowOrder() {
        // flags=0x03: normal 98/72, fast 97/74, slow 99/70
        val m = PlxCodec.decodeContinuous(hexToBytes("03 62 00 48 00 61 00 4A 00 63 00 46 00"))
        assertEquals(97.0, m.fast!!.spo2.toDoubleOrNull()); assertEquals(74.0, m.fast!!.pulseRate.toDoubleOrNull())
        assertEquals(99.0, m.slow!!.spo2.toDoubleOrNull()); assertEquals(70.0, m.slow!!.pulseRate.toDoubleOrNull())
    }

    @Test fun deviceSensorStatusBits() {
        // DSS = bit 5 (low perfusion) + bit 11 (unconnected to user) = 0x000820
        val m = PlxCodec.decodeContinuous(hexToBytes("08 FF 07 FF 07 20 08 00"))
        assertEquals(
            setOf(DeviceSensorStatus.LOW_PERFUSION_DETECTED, DeviceSensorStatus.SENSOR_UNCONNECTED_TO_USER),
            m.deviceSensorStatus,
        )
    }

    @Test fun continuousEncodeMatchesVector() {
        val m = PlxContinuousMeasurement(
            normal = SpO2PR.of(98.0, 72.0),
            measurementStatus = setOf(MeasurementStatus.DATA_FOR_TESTING),
            deviceSensorStatus = emptySet(),
            pulseAmplitudeIndex = SFloat.fromDouble(3.5),
        )
        assertEquals("1C 62 00 48 00 00 08 00 00 00 23 F0", PlxCodec.encodeContinuous(m).toHex())
    }

    @Test fun continuousMaxSizeFitsDefaultMtu() {
        val m = PlxContinuousMeasurement(
            normal = SpO2PR.of(98.0, 72.0), fast = SpO2PR.of(98.0, 72.0), slow = SpO2PR.of(98.0, 72.0),
            measurementStatus = emptySet(), deviceSensorStatus = emptySet(), pulseAmplitudeIndex = SFloat.fromDouble(1.0),
        )
        assertEquals(20, PlxCodec.encodeContinuous(m).size)
    }

    // ------------------------------------------------------------ spot-check

    @Test fun spotCheckWithTimestamp() {
        val m = PlxCodec.decodeSpotCheck(hexToBytes("01 61 00 50 00 EA 07 0C 15 0A 1E 00"))
        assertEquals(97.0, m.value.spo2.toDoubleOrNull())
        assertEquals(80.0, m.value.pulseRate.toDoubleOrNull())
        assertEquals(BleDateTime(2026, 12, 21, 10, 30, 0), m.timestamp)
        assertEquals(false, m.deviceClockNotSet)
    }

    @Test fun spotCheckClockNotSetFlag() {
        val m = PlxCodec.decodeSpotCheck(hexToBytes("10 61 00 50 00"))
        assertTrue(m.deviceClockNotSet)
        assertNull(m.timestamp)
    }

    @Test fun spotCheckRoundTrip() {
        val original = PlxSpotCheckMeasurement(
            value = SpO2PR.of(96.0, 81.0),
            timestamp = BleDateTime(2026, 1, 2, 3, 4, 5),
            measurementStatus = setOf(MeasurementStatus.VALIDATED_DATA, MeasurementStatus.DATA_FOR_TESTING),
            deviceSensorStatus = setOf(DeviceSensorStatus.LOW_PERFUSION_DETECTED),
            pulseAmplitudeIndex = SFloat.fromDouble(0.4),
        )
        val bytes = PlxCodec.encodeSpotCheck(original)
        assertEquals(19, bytes.size)
        assertEquals(original, PlxCodec.decodeSpotCheck(bytes))
    }

    // ------------------------------------------------------------ features

    @Test fun featuresVector() {
        val f = PlxCodec.decodeFeatures(hexToBytes("4B 00 60 E8 60 0C 00"))
        assertEquals(
            setOf(
                PlxSupportedFeature.MEASUREMENT_STATUS, PlxSupportedFeature.DEVICE_AND_SENSOR_STATUS,
                PlxSupportedFeature.SPOT_CHECK_TIMESTAMP, PlxSupportedFeature.PULSE_AMPLITUDE_INDEX,
            ),
            f.supported,
        )
        assertTrue(MeasurementStatus.DATA_FOR_TESTING in f.measurementStatusSupport!!)
        assertTrue(DeviceSensorStatus.SENSOR_UNCONNECTED_TO_USER in f.deviceSensorStatusSupport!!)
    }

    @Test fun featuresWithoutOptionalFields() {
        val f = PlxCodec.decodeFeatures(hexToBytes("10 00"))
        assertEquals(setOf(PlxSupportedFeature.SPO2PR_FAST), f.supported)
        assertNull(f.measurementStatusSupport)
        assertEquals("10 00", PlxCodec.encodeFeatures(PlxFeatures(setOf(PlxSupportedFeature.SPO2PR_FAST))).toHex())
    }

    // ------------------------------------------------------------ robustness

    @Test fun truncatedPacketsThrow() {
        assertFailsWith<ProtocolParseException> { PlxCodec.decodeContinuous(hexToBytes("00 62 00")) }
        assertFailsWith<ProtocolParseException> { PlxCodec.decodeContinuous(hexToBytes("04 62 00 48 00 00")) } // MS flag, 1 byte
        assertFailsWith<ProtocolParseException> { PlxCodec.decodeSpotCheck(hexToBytes("01 61 00 50 00 EA 07")) }
        assertFailsWith<ProtocolParseException> { PlxCodec.decodeFeatures(byteArrayOf()) }
    }

    @Test fun trailingBytesAndReservedFlagsAreIgnored() {
        val m = PlxCodec.decodeContinuous(hexToBytes("E0 62 00 48 00 AA BB"))
        assertEquals(98.0, m.normal.spo2.toDoubleOrNull())
    }

    @Test fun randomBytesNeverCrashWithUnexpectedException() {
        var seed = 42L
        fun next(): Int { seed = (seed * 6364136223846793005L + 1442695040888963407L); return (seed ushr 33).toInt() }
        repeat(2_000) {
            val len = (next() and 0x1F)
            val bytes = ByteArray(len) { (next() and 0xFF).toByte() }
            for (decode in listOf(PlxCodec::decodeContinuous, PlxCodec::decodeSpotCheck, PlxCodec::decodeFeatures)) {
                try { decode(bytes) } catch (_: ProtocolParseException) { /* expected for short input */ }
            }
        }
    }
}

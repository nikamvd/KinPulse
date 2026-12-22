package app.kinpulse.protocol

import app.kinpulse.protocol.codec.SFloat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SFloatTest {

    @Test fun decodesIntegers() {
        assertEquals(98.0, SFloat(0x0062).toDoubleOrNull())
        assertEquals(72.0, SFloat(0x0048).toDoubleOrNull())
    }

    @Test fun decodesNegativeExponent() {
        assertEquals(97.5, SFloat(0xF3CF).toDoubleOrNull()!!, 1e-9)
        assertEquals(3.5, SFloat(0xF023).toDoubleOrNull()!!, 1e-9)
    }

    @Test fun decodesNegativeMantissa() {
        // mantissa 0xFFF = -1, exponent 0
        assertEquals(-1.0, SFloat(0x0FFF).toDoubleOrNull())
    }

    @Test fun specialValuesDecodeToNull() {
        for (raw in listOf(0x07FF, 0x0800, 0x07FE, 0x0802, 0x0801)) {
            assertNull(SFloat(raw).toDoubleOrNull(), "raw=0x${raw.toString(16)}")
        }
        assertEquals(SFloat.Kind.NAN, SFloat(0x07FF).kind)
        assertEquals(SFloat.Kind.NRES, SFloat(0x0800).kind)
        assertEquals(SFloat.Kind.POSITIVE_INFINITY, SFloat(0x07FE).kind)
        assertEquals(SFloat.Kind.NEGATIVE_INFINITY, SFloat(0x0802).kind)
        assertEquals(SFloat.Kind.RESERVED, SFloat(0x0801).kind)
    }

    @Test fun encodesWithLargestExactExponent() {
        assertEquals(0x0062, SFloat.fromDouble(98.0).raw)
        assertEquals(0xF3CF, SFloat.fromDouble(97.5).raw)
        assertEquals(0xF023, SFloat.fromDouble(3.5).raw)
        assertEquals(0, SFloat.fromDouble(0.0).raw)
    }

    @Test fun encodesNonFinite() {
        assertEquals(SFloat.NAN, SFloat.fromDouble(Double.NaN))
        assertEquals(SFloat.POSITIVE_INFINITY, SFloat.fromDouble(Double.POSITIVE_INFINITY))
        assertEquals(SFloat.NEGATIVE_INFINITY, SFloat.fromDouble(Double.NEGATIVE_INFINITY))
    }

    @Test fun roundTripsTypicalReadings() {
        val values = listOf(0.1, 0.4, 3.5, 12.25, 50.0, 70.0, 88.0, 97.5, 99.0, 100.0, 180.0, 250.0, -4.2)
        for (v in values) {
            val decoded = SFloat.fromDouble(v).toDoubleOrNull()
            assertTrue(decoded != null && kotlin.math.abs(decoded - v) < 1e-9, "round trip failed for $v -> $decoded")
        }
    }
}

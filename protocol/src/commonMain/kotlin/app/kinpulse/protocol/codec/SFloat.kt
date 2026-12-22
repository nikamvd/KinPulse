package app.kinpulse.protocol.codec

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * IEEE-11073 16-bit SFLOAT ("medfloat16"): value = mantissa * 10^exponent.
 * Bits 15..12 = signed 4-bit exponent, bits 11..0 = signed 12-bit mantissa.
 */
data class SFloat(val raw: Int) {

    enum class Kind { NUMBER, NAN, NRES, POSITIVE_INFINITY, NEGATIVE_INFINITY, RESERVED }

    init {
        require(raw in 0..0xFFFF) { "SFLOAT raw value must be 16-bit, was $raw" }
    }

    val kind: Kind
        get() = when (raw) {
            RAW_NAN -> Kind.NAN
            RAW_NRES -> Kind.NRES
            RAW_POSITIVE_INFINITY -> Kind.POSITIVE_INFINITY
            RAW_NEGATIVE_INFINITY -> Kind.NEGATIVE_INFINITY
            RAW_RESERVED -> Kind.RESERVED
            else -> Kind.NUMBER
        }

    val isNumber: Boolean get() = kind == Kind.NUMBER

    val mantissa: Int
        get() {
            val m = raw and 0x0FFF
            return if (m >= 0x0800) m - 0x1000 else m
        }

    val exponent: Int
        get() {
            val e = (raw shr 12) and 0x0F
            return if (e >= 8) e - 16 else e
        }

    /** Numeric value, or null for NaN / NRes / reserved / infinities. */
    fun toDoubleOrNull(): Double? =
        if (isNumber) mantissa * 10.0.pow(exponent) else null

    override fun toString(): String = when (kind) {
        Kind.NUMBER -> toDoubleOrNull().toString()
        else -> kind.name
    }

    companion object {
        const val RAW_NAN = 0x07FF
        const val RAW_NRES = 0x0800
        const val RAW_POSITIVE_INFINITY = 0x07FE
        const val RAW_NEGATIVE_INFINITY = 0x0802
        const val RAW_RESERVED = 0x0801

        val NAN = SFloat(RAW_NAN)
        val NRES = SFloat(RAW_NRES)
        val POSITIVE_INFINITY = SFloat(RAW_POSITIVE_INFINITY)
        val NEGATIVE_INFINITY = SFloat(RAW_NEGATIVE_INFINITY)

        /** Mantissas reserved for special values are avoided when encoding numbers. */
        private const val MAX_MANTISSA = 2045

        fun of(mantissa: Int, exponent: Int): SFloat {
            require(mantissa in -2048..2047) { "mantissa out of range: $mantissa" }
            require(exponent in -8..7) { "exponent out of range: $exponent" }
            return SFloat(((exponent and 0x0F) shl 12) or (mantissa and 0x0FFF))
        }

        /**
         * Encodes [value] using the largest exponent that represents it exactly
         * (98.0 -> 98e0, 97.5 -> 975e-1). Values that need more than [maxDecimals]
         * decimals are rounded. Non-finite doubles map to NaN / ±INFINITY.
         */
        fun fromDouble(value: Double, maxDecimals: Int = 2): SFloat {
            if (value.isNaN()) return NAN
            if (value == Double.POSITIVE_INFINITY) return POSITIVE_INFINITY
            if (value == Double.NEGATIVE_INFINITY) return NEGATIVE_INFINITY
            if (value == 0.0) return SFloat(0)

            val tolerance = 1e-9 * maxOf(1.0, abs(value))
            for (e in 7 downTo -maxDecimals) {
                val m = (value / 10.0.pow(e)).roundToLong()
                if (abs(m) <= MAX_MANTISSA && abs(m * 10.0.pow(e) - value) < tolerance) {
                    return of(m.toInt(), e)
                }
            }
            for (e in -maxDecimals..7) {
                val m = (value / 10.0.pow(e)).roundToLong()
                if (abs(m) <= MAX_MANTISSA) return of(m.toInt(), e)
            }
            return if (value > 0) POSITIVE_INFINITY else NEGATIVE_INFINITY
        }
    }
}

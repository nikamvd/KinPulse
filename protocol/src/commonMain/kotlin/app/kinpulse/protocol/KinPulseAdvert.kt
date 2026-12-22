package app.kinpulse.protocol

/**
 * What a KinPulse oximeter broadcasts before anyone connects: the last four digits printed on
 * its label, and whether it is in setup mode. Carried as manufacturer data.
 *
 * Layout (8 bytes): 'K' 'P' · version · flags (bit 0 = setup mode) · four ASCII digits.
 *
 * The label is only a hint for people and for finding a saved device quickly. Four digits can
 * repeat, so identity is always confirmed with the full serial number after connecting.
 */
data class KinPulseAdvert(val label: String, val setupMode: Boolean) {

    init { require(isLabel(label)) { "Label must be four digits" } }

    fun encode(): ByteArray =
        byteArrayOf('K'.code.toByte(), 'P'.code.toByte(), VERSION, if (setupMode) 1 else 0) + label.encodeToByteArray()

    companion object {
        /**
         * 0xFFFF is reserved by the Bluetooth SIG for internal testing. A product on sale needs
         * its own company identifier; change it here and nowhere else.
         */
        const val COMPANY_ID = 0xFFFF
        private const val VERSION: Byte = 1
        private const val SIZE = 8

        /** Null when the bytes come from something else, which is normal: 0xFFFF is shared. */
        fun parse(data: ByteArray?): KinPulseAdvert? {
            if (data == null || data.size < SIZE) return null
            if (data[0] != 'K'.code.toByte() || data[1] != 'P'.code.toByte() || data[2] != VERSION) return null
            val label = data.decodeToString(4, SIZE)
            if (!isLabel(label)) return null
            return KinPulseAdvert(label, setupMode = data[3].toInt() and 1 != 0)
        }

        /** Label for a serial such as KP-SIM-004821 → 4821. Null if it doesn't end in four digits. */
        fun labelOf(serial: String?): String? = serial?.takeLast(4)?.takeIf(::isLabel)

        private fun isLabel(s: String) = s.length == 4 && s.all { it in '0'..'9' }
    }
}

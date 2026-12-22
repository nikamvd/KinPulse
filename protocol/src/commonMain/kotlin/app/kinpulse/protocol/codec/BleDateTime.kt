package app.kinpulse.protocol.codec

/**
 * Bluetooth "Date Time" (7 bytes): year u16 LE, month, day, hours, minutes, seconds.
 * A zero year or month means "not known" per the spec.
 */
data class BleDateTime(
    val year: Int,
    val month: Int,
    val day: Int,
    val hours: Int,
    val minutes: Int,
    val seconds: Int,
) {
    val isKnown: Boolean get() = year != 0 && month != 0 && day != 0

    override fun toString(): String =
        "${year.pad(4)}-${month.pad(2)}-${day.pad(2)} ${hours.pad(2)}:${minutes.pad(2)}:${seconds.pad(2)}"

    private fun Int.pad(n: Int) = toString().padStart(n, '0')

    companion object {
        const val SIZE = 7

        fun read(r: ByteReader): BleDateTime = BleDateTime(
            year = r.u16("timestamp.year"),
            month = r.u8("timestamp.month"),
            day = r.u8("timestamp.day"),
            hours = r.u8("timestamp.hours"),
            minutes = r.u8("timestamp.minutes"),
            seconds = r.u8("timestamp.seconds"),
        )
    }

    fun write(w: ByteWriter) {
        w.u16(year).u8(month).u8(day).u8(hours).u8(minutes).u8(seconds)
    }
}

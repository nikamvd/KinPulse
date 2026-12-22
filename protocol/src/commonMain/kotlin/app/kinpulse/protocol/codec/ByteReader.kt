package app.kinpulse.protocol.codec

/** Thrown when a characteristic value is shorter or otherwise inconsistent with its flags. */
class ProtocolParseException(message: String) : Exception(message)

/** Little-endian reader over a GATT characteristic value. */
class ByteReader(private val bytes: ByteArray) {
    var position: Int = 0
        private set

    val remaining: Int get() = bytes.size - position

    private fun need(n: Int, what: String) {
        if (remaining < n) {
            throw ProtocolParseException("Need $n byte(s) for $what at offset $position, only $remaining left")
        }
    }

    fun u8(what: String = "uint8"): Int {
        need(1, what)
        return bytes[position++].toInt() and 0xFF
    }

    fun u16(what: String = "uint16"): Int {
        need(2, what)
        val v = (bytes[position].toInt() and 0xFF) or ((bytes[position + 1].toInt() and 0xFF) shl 8)
        position += 2
        return v
    }

    fun u24(what: String = "uint24"): Int {
        need(3, what)
        val v = (bytes[position].toInt() and 0xFF) or
            ((bytes[position + 1].toInt() and 0xFF) shl 8) or
            ((bytes[position + 2].toInt() and 0xFF) shl 16)
        position += 3
        return v
    }

    fun sfloat(what: String = "SFLOAT"): SFloat = SFloat(u16(what))
}

/** Little-endian writer for building characteristic values (used by the simulator and tests). */
class ByteWriter {
    private val out = ArrayList<Byte>(20)

    fun u8(v: Int): ByteWriter = apply { out.add((v and 0xFF).toByte()) }

    fun u16(v: Int): ByteWriter = apply {
        out.add((v and 0xFF).toByte())
        out.add(((v shr 8) and 0xFF).toByte())
    }

    fun u24(v: Int): ByteWriter = apply {
        u16(v and 0xFFFF)
        out.add(((v shr 16) and 0xFF).toByte())
    }

    fun sfloat(v: SFloat): ByteWriter = u16(v.raw)

    fun toByteArray(): ByteArray = out.toByteArray()
}

fun ByteArray.toHex(): String = joinToString(" ") { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

fun hexToBytes(hex: String): ByteArray =
    hex.split(' ', ':', '-').filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()

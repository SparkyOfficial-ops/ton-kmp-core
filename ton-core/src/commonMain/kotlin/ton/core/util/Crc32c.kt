package ton.core.util

/**
 * CRC32C (Castagnoli, polynomial 0x1EDC6F41 / reflected 0x82F63B78) used by TON BoC.
 */
object Crc32c {
    private const val POLY = 0x82F63B78.toInt()

    private val table = IntArray(256) { i ->
        var crc = i
        repeat(8) {
            crc = if ((crc and 1) != 0) {
                (crc ushr 1) xor POLY
            } else {
                crc ushr 1
            }
        }
        crc
    }

    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        require(offset >= 0 && length >= 0 && offset + length <= data.size) {
            "Invalid range: offset=$offset, length=$length, size=${data.size}"
        }
        var crc = -1
        for (i in offset until offset + length) {
            val idx = (crc xor (data[i].toInt() and 0xFF)) and 0xFF
            crc = (crc ushr 8) xor table[idx]
        }
        return crc xor -1
    }
}

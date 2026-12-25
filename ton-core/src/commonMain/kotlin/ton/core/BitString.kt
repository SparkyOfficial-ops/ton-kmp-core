package ton.core

import ton.core.util.Hex

/**
 * Immutable sequence of bits (0..1023 bits for TON cells).
 */
class BitString private constructor(
    private val data: ByteArray,
    val length: Int
) {
    operator fun get(index: Int): Boolean {
        require(index in 0 until length) { "Bit index $index out of bounds for length $length" }
        val byteIndex = index / 8
        val bitIndex = 7 - (index % 8)
        return ((data[byteIndex].toInt() ushr bitIndex) and 1) == 1
    }

    fun slice(startIndex: Int, endIndex: Int = length): BitString {
        require(startIndex in 0..endIndex && endIndex <= length) {
            "Invalid bit slice [$startIndex, $endIndex) for length $length"
        }
        val len = endIndex - startIndex
        val out = ByteArray((len + 7) / 8)
        for (i in 0 until len) {
            if (this[startIndex + i]) {
                out[i / 8] = (out[i / 8].toInt() or (1 shl (7 - (i % 8)))).toByte()
            }
        }
        return BitString(out, len)
    }

    /** Returns raw bytes, zero-padded at the end if [length] is not byte-aligned. */
    fun toByteArray(): ByteArray = data.copyOf()

    /**
     * Returns TON augmented bytes: if [length] is not divisible by 8,
     * appends a single `1` completion bit followed by `0` bits to the next byte boundary.
     */
    fun toAugmentedByteArray(): ByteArray {
        val rem = length % 8
        if (rem == 0) return data.copyOf()
        val copy = data.copyOf()
        val lastIdx = copy.size - 1
        // Clear any trailing bits below rem and set the completion bit at position (7 - rem)
        val mask = (0xFF shl (8 - rem)) and 0xFF
        val completionBit = 1 shl (7 - rem)
        copy[lastIdx] = ((copy[lastIdx].toInt() and mask) or completionBit).toByte()
        return copy
    }

    fun toBinaryString(): String = buildString(length) {
        for (i in 0 until length) append(if (this@BitString[i]) '1' else '0')
    }

    fun toHex(): String = Hex.encode(toByteArray())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BitString) return false
        if (length != other.length) return false
        for (i in 0 until length) {
            if (this[i] != other[i]) return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = length
        for (i in 0 until length) {
            result = 31 * result + if (this[i]) 1 else 0
        }
        return result
    }

    override fun toString(): String = "BitString(len=$length, hex=${toHex()})"

    companion object {
        val EMPTY = BitString(ByteArray(0), 0)

        fun of(bytes: ByteArray, bitLength: Int = bytes.size * 8): BitString {
            require(bitLength >= 0) { "bitLength must be >= 0" }
            val requiredBytes = (bitLength + 7) / 8
            require(bytes.size >= requiredBytes) {
                "Not enough bytes (${bytes.size}) for bitLength=$bitLength"
            }
            val copy = bytes.copyOf(requiredBytes)
            val rem = bitLength % 8
            if (rem != 0 && copy.isNotEmpty()) {
                val mask = (0xFF shl (8 - rem)) and 0xFF
                copy[copy.lastIndex] = (copy[copy.lastIndex].toInt() and mask).toByte()
            }
            return BitString(copy, bitLength)
        }

        fun fromAugmentedBytes(bytes: ByteArray, hasCompletionTag: Boolean): BitString {
            if (!hasCompletionTag) return of(bytes, bytes.size * 8)
            require(bytes.isNotEmpty()) { "Augmented byte array cannot be empty when completion tag is set" }
            var totalBits = bytes.size * 8
            // Find the lowest set bit (the '1' completion tag) from the end
            var lastByte = bytes.last().toInt() and 0xFF
            require(lastByte != 0) { "Invalid augmented bytes: last byte is 0x00" }
            var trailingZeros = 0
            while ((lastByte and 1) == 0) {
                lastByte = lastByte ushr 1
                trailingZeros++
            }
            totalBits -= (trailingZeros + 1)
            return of(bytes, totalBits)
        }

        fun fromBinary(binary: String): BitString {
            val clean = binary.replace("_", "").replace(" ", "")
            val bytes = ByteArray((clean.length + 7) / 8)
            for (i in clean.indices) {
                when (clean[i]) {
                    '1' -> bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (7 - (i % 8)))).toByte()
                    '0' -> Unit
                    else -> throw IllegalArgumentException("Invalid binary char '${clean[i]}'")
                }
            }
            return BitString(bytes, clean.length)
        }
    }
}

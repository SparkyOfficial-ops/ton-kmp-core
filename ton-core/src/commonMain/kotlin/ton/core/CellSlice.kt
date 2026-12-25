package ton.core

/**
 * Sequential reader over a [Cell]'s bits and child references.
 */
class CellSlice(private val cell: Cell) {
    private var bitOffset = 0
    private var refOffset = 0

    val remainingBits: Int get() = cell.bits.length - bitOffset
    val remainingRefs: Int get() = cell.refs.size - refOffset

    fun loadBit(): Boolean {
        require(remainingBits >= 1) { "CellSlice underflow: no bits remaining" }
        return cell.bits[bitOffset++]
    }

    fun loadBits(count: Int): BitString {
        require(count >= 0 && count <= remainingBits) {
            "CellSlice underflow: requested $count bits, only $remainingBits remaining"
        }
        val result = cell.bits.slice(bitOffset, bitOffset + count)
        bitOffset += count
        return result
    }

    fun loadBytes(byteCount: Int): ByteArray {
        require(byteCount >= 0 && byteCount * 8 <= remainingBits) {
            "CellSlice underflow: requested $byteCount bytes, only $remainingBits bits remaining"
        }
        val out = ByteArray(byteCount)
        for (i in 0 until byteCount) {
            out[i] = loadUint(8).toByte()
        }
        return out
    }

    fun loadUint(bits: Int): Long {
        require(bits in 0..64) { "loadUint(Long) supports 0..64 bits, got $bits" }
        return loadUint64(bits).toLong()
    }

    fun loadUint64(bits: Int): ULong {
        require(bits in 0..64) { "loadUint64 supports 0..64 bits, got $bits" }
        require(bits <= remainingBits) {
            "CellSlice underflow: requested $bits bits, only $remainingBits remaining"
        }
        var result = 0UL
        repeat(bits) {
            result = (result shl 1) or (if (loadBit()) 1UL else 0UL)
        }
        return result
    }

    fun loadInt(bits: Int): Long {
        require(bits in 1..64) { "loadInt supports 1..64 bits, got $bits" }
        require(bits <= remainingBits) {
            "CellSlice underflow: requested $bits bits, only $remainingBits remaining"
        }
        val sign = loadBit()
        var value = if (sign) -1L else 0L
        repeat(bits - 1) {
            value = (value shl 1) or (if (loadBit()) 1L else 0L)
        }
        return value
    }

    fun loadRef(): Cell {
        require(remainingRefs >= 1) { "CellSlice underflow: no refs remaining" }
        return cell.refs[refOffset++]
    }

    fun loadMaybeRef(): Cell? = if (loadBit()) loadRef() else null

    /**
     * Reads TL-B `MsgAddress` (`addr_none$00` or `addr_std$10`).
     * `addr_extern$01`, `addr_var$11`, and anycast prefixes are not supported.
     */
    fun loadAddress(): Address? {
        return when (val tag = loadUint(2).toInt()) {
            0 -> null // addr_none
            2 -> {    // addr_std
                val hasAnycast = loadBit()
                if (hasAnycast) {
                    throw UnsupportedOperationException("Anycast addresses are not supported")
                }
                val workchain = loadInt(8).toInt()
                val hashPart = loadBytes(Address.HASH_SIZE)
                Address(workchain = workchain, hashPart = hashPart)
            }
            else -> throw UnsupportedOperationException("Unsupported MsgAddress tag: $tag")
        }
    }

    fun loadCoins(): Coins {
        val byteLen = loadUint(4).toInt()
        if (byteLen == 0) return Coins.ZERO
        return Coins.ofBigEndianBytes(loadBytes(byteLen))
    }

    /**
     * Reads UTF-8 text from the remaining bytes of this cell and follows any
     * single-ref snake-data continuation chain.
     */
    fun loadStringTail(): String {
        val chunks = mutableListOf<ByteArray>()
        var totalLen = 0
        var current = this
        while (true) {
            val byteCount = current.remainingBits / 8
            if (byteCount > 0) {
                val bytes = current.loadBytes(byteCount)
                chunks.add(bytes)
                totalLen += bytes.size
            }
            if (current.remainingRefs == 0) break
            require(current.remainingRefs == 1) {
                "Snake string cell must have at most 1 ref, got ${current.remainingRefs}"
            }
            current = current.loadRef().beginParse()
        }
        if (chunks.isEmpty()) return ""
        if (chunks.size == 1) return chunks[0].decodeToString()
        val merged = ByteArray(totalLen)
        var offset = 0
        for (chunk in chunks) {
            chunk.copyInto(merged, offset)
            offset += chunk.size
        }
        return merged.decodeToString()
    }

    fun endParse() {
        require(remainingBits == 0 && remainingRefs == 0) {
            "CellSlice not fully consumed: $remainingBits bits and $remainingRefs refs left"
        }
    }
}

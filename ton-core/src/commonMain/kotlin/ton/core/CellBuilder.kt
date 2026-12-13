package ton.core

/**
 * Mutable builder for constructing a TON [Cell].
 */
class CellBuilder {
    private val buffer = ByteArray(128) // 1024 bits capacity (max cell is 1023)
    private var bitLength = 0
    private val refs = mutableListOf<Cell>()

    val bitsUsed: Int get() = bitLength
    val availableBits: Int get() = Cell.MAX_BITS - bitLength
    val refsUsed: Int get() = refs.size
    val availableRefs: Int get() = Cell.MAX_REFS - refs.size

    fun storeBit(bit: Boolean): CellBuilder {
        require(bitLength + 1 <= Cell.MAX_BITS) {
            "CellBuilder bit overflow: cannot write 1 bit (used=$bitLength)"
        }
        if (bit) {
            val byteIdx = bitLength / 8
            val bitIdx = 7 - (bitLength % 8)
            buffer[byteIdx] = (buffer[byteIdx].toInt() or (1 shl bitIdx)).toByte()
        }
        bitLength++
        return this
    }

    fun storeBits(bits: BitString): CellBuilder {
        require(bitLength + bits.length <= Cell.MAX_BITS) {
            "CellBuilder bit overflow: cannot write ${bits.length} bits (used=$bitLength)"
        }
        for (i in 0 until bits.length) {
            storeBit(bits[i])
        }
        return this
    }

    fun storeBytes(bytes: ByteArray): CellBuilder {
        require(bitLength + bytes.size * 8 <= Cell.MAX_BITS) {
            "CellBuilder bit overflow: cannot write ${bytes.size} bytes (used=$bitLength)"
        }
        for (b in bytes) {
            storeUint((b.toInt() and 0xFF).toLong(), 8)
        }
        return this
    }

    fun storeUint(value: Long, bits: Int): CellBuilder {
        require(bits in 0..64) { "storeUint(Long) supports 0..64 bits, got $bits" }
        require(value >= 0L) { "Unsigned value cannot be negative: $value" }
        if (bits < 63) {
            val max = (1L shl bits) - 1L
            require(value <= max) { "Value $value does not fit in $bits unsigned bits" }
        }
        return storeUint(value.toULong(), bits)
    }

    fun storeUint(value: ULong, bits: Int): CellBuilder {
        require(bits in 0..64) { "storeUint(ULong) supports 0..64 bits, got $bits" }
        require(bitLength + bits <= Cell.MAX_BITS) {
            "CellBuilder bit overflow: cannot write $bits bits (used=$bitLength)"
        }
        for (i in bits - 1 downTo 0) {
            storeBit(((value shr i) and 1UL) == 1UL)
        }
        return this
    }

    fun storeInt(value: Long, bits: Int): CellBuilder {
        require(bits in 1..64) { "storeInt(Long) supports 1..64 bits, got $bits" }
        require(bitLength + bits <= Cell.MAX_BITS) {
            "CellBuilder bit overflow: cannot write $bits bits (used=$bitLength)"
        }
        if (bits < 64) {
            val min = -(1L shl (bits - 1))
            val max = (1L shl (bits - 1)) - 1L
            require(value in min..max) { "Signed value $value does not fit in $bits bits" }
        }
        for (i in bits - 1 downTo 0) {
            storeBit(((value ushr i) and 1L) == 1L)
        }
        return this
    }

    fun storeRef(cell: Cell): CellBuilder {
        require(refs.size < Cell.MAX_REFS) {
            "CellBuilder ref overflow: already has ${refs.size} refs"
        }
        refs.add(cell)
        return this
    }

    fun storeMaybeRef(cell: Cell?): CellBuilder {
        if (cell == null) {
            storeBit(false)
        } else {
            storeBit(true)
            storeRef(cell)
        }
        return this
    }

    /**
     * Encodes TL-B `MsgAddress`:
     * - `null` -> `addr_none$00`
     * - non-null -> `addr_std$10 anycast:(Maybe Anycast)=0 workchain_id:int8 address:bits256`
     */
    fun storeAddress(address: Address?): CellBuilder {
        if (address == null) {
            storeUint(0L, 2)
        } else {
            storeUint(2L, 2) // addr_std$10
            storeBit(false)  // anycast = nothing$0
            storeInt(address.workchain.toLong(), 8)
            storeBytes(address.hashPart)
        }
        return this
    }

    /**
     * Encodes TL-B `Grams` / `VarUInteger 16`:
     * 4-bit byte length (0..15) followed by big-endian unsigned integer bytes.
     */
    fun storeCoins(coins: Coins): CellBuilder {
        val v = coins.nanotons
        if (v == 0L) {
            storeUint(0L, 4)
            return this
        }
        val bytesNeeded = byteLengthUnsigned(v)
        storeUint(bytesNeeded.toLong(), 4)
        for (i in bytesNeeded - 1 downTo 0) {
            storeUint((v ushr (i * 8)) and 0xFFL, 8)
        }
        return this
    }

    fun storeStringTail(text: String): CellBuilder {
        storeBytes(text.encodeToByteArray())
        return this
    }

    fun endCell(): Cell {
        val byteCount = (bitLength + 7) / 8
        return Cell(
            bits = BitString.of(buffer.copyOf(byteCount), bitLength),
            refs = refs.toList(),
            type = CellType.ORDINARY
        )
    }

    private fun byteLengthUnsigned(value: Long): Int {
        var v = value
        var len = 0
        while (v > 0L) {
            len++
            v = v ushr 8
        }
        return len
    }
}

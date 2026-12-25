package ton.core

/**
 * Represents unsigned TON / Jetton amounts in base units (nanotons for TON: 1 TON = 10^9 nanotons).
 *
 * Uses a 128-bit unsigned integer internally so it supports the full TL-B `VarUInteger 16`
 * range (up to 15 bytes / 120 bits), including 18-decimal Jetton amounts.
 */
class Coins private constructor(
    private val high: ULong,
    private val low: ULong
) : Comparable<Coins> {

    /**
     * Value as a signed 64-bit [Long]. Throws [ArithmeticException] if the value exceeds [Long.MAX_VALUE].
     */
    val nanotons: Long
        get() {
            if (high != 0UL || low > Long.MAX_VALUE.toULong()) {
                throw ArithmeticException("Coins value ${toRawString()} exceeds Long.MAX_VALUE")
            }
            return low.toLong()
        }

    val isZero: Boolean get() = high == 0UL && low == 0UL

    operator fun plus(other: Coins): Coins {
        val newLow = low + other.low
        val carry = if (newLow < low) 1UL else 0UL
        if (other.high > ULong.MAX_VALUE - high) {
            throw ArithmeticException("Coins overflow: ${toRawString()} + ${other.toRawString()}")
        }
        val highSum = high + other.high
        if (carry == 1UL && highSum == ULong.MAX_VALUE) {
            throw ArithmeticException("Coins overflow: ${toRawString()} + ${other.toRawString()}")
        }
        return Coins(highSum + carry, newLow)
    }

    operator fun minus(other: Coins): Coins {
        if (this < other) {
            throw ArithmeticException("Coins underflow: ${toRawString()} - ${other.toRawString()}")
        }
        val borrow = if (low < other.low) 1UL else 0UL
        val newLow = low - other.low
        val newHigh = high - other.high - borrow
        return Coins(newHigh, newLow)
    }

    operator fun times(multiplier: Long): Coins {
        require(multiplier >= 0L) { "Multiplier cannot be negative: $multiplier" }
        if (isZero || multiplier == 0L) return ZERO
        val factor = multiplier.toULong()

        val lowLo = low and 0xFFFF_FFFFUL
        val lowHi = low shr 32
        val fLo = factor and 0xFFFF_FFFFUL
        val fHi = factor shr 32

        val p0 = lowLo * fLo
        val p1 = lowLo * fHi
        val p2 = lowHi * fLo
        val p3 = lowHi * fHi

        val mid = (p0 shr 32) + (p1 and 0xFFFF_FFFFUL) + (p2 and 0xFFFF_FFFFUL)
        val resLow = (p0 and 0xFFFF_FFFFUL) or (mid shl 32)
        val carry = p3 + (p1 shr 32) + (p2 shr 32) + (mid shr 32)

        if (high != 0UL && high > ULong.MAX_VALUE / factor) {
            throw ArithmeticException("Coins overflow: ${toRawString()} * $multiplier")
        }
        val hiProd = high * factor
        if (hiProd > ULong.MAX_VALUE - carry) {
            throw ArithmeticException("Coins overflow: ${toRawString()} * $multiplier")
        }
        return Coins(hiProd + carry, resLow)
    }

    override fun compareTo(other: Coins): Int {
        val hiCmp = high.compareTo(other.high)
        return if (hiCmp != 0) hiCmp else low.compareTo(other.low)
    }

    /**
     * Returns minimal big-endian unsigned byte representation (empty array for zero, up to 16 bytes).
     */
    fun toBigEndianBytes(): ByteArray {
        if (isZero) return ByteArray(0)
        val full = ByteArray(16)
        for (i in 0 until 8) {
            full[i] = ((high shr ((7 - i) * 8)) and 0xFFUL).toByte()
            full[8 + i] = ((low shr ((7 - i) * 8)) and 0xFFUL).toByte()
        }
        val firstNonZero = full.indexOfFirst { it != 0.toByte() }
        return full.copyOfRange(firstNonZero, 16)
    }

    /**
     * Returns the raw base-unit amount as an unsigned decimal string.
     */
    fun toRawString(): String {
        if (high == 0UL) return low.toString()
        val chunks = mutableListOf<ULong>()
        var h = high
        var l = low
        val base = 1_000_000_000UL
        while (h != 0UL || l != 0UL) {
            val l0 = (h shr 32).toUInt().toULong()
            val l1 = h.toUInt().toULong()
            val l2 = (l shr 32).toUInt().toULong()
            val l3 = l.toUInt().toULong()

            var rem = 0UL
            val q0 = ((rem shl 32) or l0).let { rem = it % base; it / base }
            val q1 = ((rem shl 32) or l1).let { rem = it % base; it / base }
            val q2 = ((rem shl 32) or l2).let { rem = it % base; it / base }
            val q3 = ((rem shl 32) or l3).let { rem = it % base; it / base }

            chunks.add(rem)
            h = (q0 shl 32) or q1
            l = (q2 shl 32) or q3
        }
        return buildString {
            append(chunks.last().toString())
            for (i in chunks.size - 2 downTo 0) {
                append(chunks[i].toString().padStart(9, '0'))
            }
        }
    }

    fun toTonString(): String {
        if (isZero) return "0"
        val raw = toRawString()
        if (raw.length <= DECIMALS) {
            val frac = raw.padStart(DECIMALS, '0').trimEnd('0')
            return if (frac.isEmpty()) "0" else "0.$frac"
        }
        val whole = raw.substring(0, raw.length - DECIMALS)
        val frac = raw.substring(raw.length - DECIMALS).trimEnd('0')
        return if (frac.isEmpty()) whole else "$whole.$frac"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Coins) return false
        return high == other.high && low == other.low
    }

    override fun hashCode(): Int = 31 * high.hashCode() + low.hashCode()

    override fun toString(): String = "${toTonString()} TON"

    companion object {
        const val DECIMALS = 9
        const val NANOTONS_PER_TON = 1_000_000_000L
        val ZERO = Coins(0UL, 0UL)

        fun ofNano(nanotons: Long): Coins {
            require(nanotons >= 0L) { "Coins cannot be negative: $nanotons" }
            return Coins(0UL, nanotons.toULong())
        }

        fun ofNano(nanotons: String): Coins {
            val trimmed = nanotons.trim()
            require(trimmed.isNotEmpty() && trimmed.all { it in '0'..'9' }) {
                "Invalid non-negative integer amount: '$nanotons'"
            }
            var acc = ZERO
            for (ch in trimmed) {
                acc = (acc * 10L) + Coins(0UL, (ch - '0').toULong())
            }
            return acc
        }

        fun ofBigEndianBytes(bytes: ByteArray): Coins {
            val firstNonZero = bytes.indexOfFirst { it != 0.toByte() }
            if (firstNonZero == -1) return ZERO
            val significantLen = bytes.size - firstNonZero
            require(significantLen <= 16) {
                "Coins value uses $significantLen bytes (max 16 bytes)"
            }
            var h = 0UL
            var l = 0UL
            for (i in firstNonZero until bytes.size) {
                val b = (bytes[i].toInt() and 0xFF).toULong()
                h = (h shl 8) or (l shr 56)
                l = (l shl 8) or b
            }
            return Coins(h, l)
        }

        fun ofTon(amount: Long): Coins = ofNano(NANOTONS_PER_TON) * amount

        fun ofTon(amount: String): Coins {
            val trimmed = amount.trim()
            require(trimmed.isNotEmpty() && !trimmed.startsWith("-")) {
                "Invalid TON amount: '$amount'"
            }
            val parts = trimmed.split('.')
            require(parts.size <= 2) { "Invalid TON decimal format: '$amount'" }

            val wholeStr = parts[0].ifEmpty { "0" }
            val wholePart = ofNano(wholeStr)
            val fracRaw = if (parts.size == 2) parts[1] else ""
            require(fracRaw.length <= DECIMALS) {
                "Too many decimal places (max $DECIMALS): '$amount'"
            }
            val fracPart = if (fracRaw.isEmpty()) {
                ZERO
            } else {
                ofNano(fracRaw.padEnd(DECIMALS, '0'))
            }

            return (wholePart * NANOTONS_PER_TON) + fracPart
        }
    }
}

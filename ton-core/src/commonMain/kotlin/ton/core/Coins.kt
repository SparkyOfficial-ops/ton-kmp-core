package ton.core

import kotlin.jvm.JvmInline

/**
 * Represents TON amounts in nanotons (1 TON = 10^9 nanotons).
 *
 * Uses [Long] internally — good enough for up to ~9.22 billion TON before overflowing.
 * If you are moving more than 9 billion TON with a 0.0.4-alpha SDK, please seek help.
 */
@JvmInline
value class Coins(val nanotons: Long) : Comparable<Coins> {
    init {
        require(nanotons >= 0L) { "Coins cannot be negative: $nanotons" }
    }

    operator fun plus(other: Coins): Coins {
        val sum = nanotons + other.nanotons
        if (sum < 0L) throw ArithmeticException("Coins overflow: $nanotons + ${other.nanotons}")
        return Coins(sum)
    }

    operator fun minus(other: Coins): Coins {
        if (nanotons < other.nanotons) {
            throw ArithmeticException("Coins underflow: $nanotons - ${other.nanotons}")
        }
        return Coins(nanotons - other.nanotons)
    }

    operator fun times(multiplier: Long): Coins {
        require(multiplier >= 0L) { "Multiplier cannot be negative: $multiplier" }
        if (nanotons == 0L || multiplier == 0L) return ZERO
        if (nanotons > Long.MAX_VALUE / multiplier) {
            throw ArithmeticException("Coins overflow: $nanotons * $multiplier")
        }
        return Coins(nanotons * multiplier)
    }

    override fun compareTo(other: Coins): Int = nanotons.compareTo(other.nanotons)

    fun toTonString(): String {
        val whole = nanotons / NANOTONS_PER_TON
        val frac = nanotons % NANOTONS_PER_TON
        if (frac == 0L) return whole.toString()
        val fracStr = frac.toString().padStart(DECIMALS, '0').trimEnd('0')
        return "$whole.$fracStr"
    }

    override fun toString(): String = "${toTonString()} TON"

    companion object {
        const val DECIMALS = 9
        const val NANOTONS_PER_TON = 1_000_000_000L
        val ZERO = Coins(0L)

        fun ofNano(nanotons: Long): Coins = Coins(nanotons)

        fun ofTon(amount: Long): Coins = Coins(NANOTONS_PER_TON) * amount

        fun ofTon(amount: String): Coins {
            val trimmed = amount.trim()
            require(trimmed.isNotEmpty() && !trimmed.startsWith("-")) {
                "Invalid TON amount: '$amount'"
            }
            val parts = trimmed.split('.')
            require(parts.size <= 2) { "Invalid TON decimal format: '$amount'" }

            val wholePart = parts[0].ifEmpty { "0" }.toLongOrNull()
                ?: throw IllegalArgumentException("Invalid integer part in '$amount'")
            val fracRaw = if (parts.size == 2) parts[1] else ""
            require(fracRaw.length <= DECIMALS) {
                "Too many decimal places (max $DECIMALS): '$amount'"
            }
            val fracPart = if (fracRaw.isEmpty()) {
                0L
            } else {
                fracRaw.padEnd(DECIMALS, '0').toLongOrNull()
                    ?: throw IllegalArgumentException("Invalid fractional part in '$amount'")
            }

            return (Coins(NANOTONS_PER_TON) * wholePart) + Coins(fracPart)
        }
    }
}

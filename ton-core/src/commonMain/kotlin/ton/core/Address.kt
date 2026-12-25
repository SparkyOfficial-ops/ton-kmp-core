package ton.core

import ton.core.util.Base64Codec
import ton.core.util.Crc16
import ton.core.util.Hex

/**
 * TON smart-contract address in raw (`workchain:hash`) or user-friendly (`EQ`/`UQ`/`kQ`/`0Q`) form.
 */
class Address(
    val workchain: Int,
    hashPart: ByteArray,
    val isBounceable: Boolean = true,
    val isTestnetOnly: Boolean = false
) {
    val hashPart: ByteArray = hashPart.copyOf()

    init {
        require(this.hashPart.size == HASH_SIZE) {
            "Address hashPart must be exactly $HASH_SIZE bytes, got ${this.hashPart.size}"
        }
        require(workchain in Byte.MIN_VALUE..Byte.MAX_VALUE) {
            "Workchain must fit in signed 8-bit integer, got $workchain"
        }
    }

    fun toRaw(): String = "$workchain:${Hex.encode(hashPart)}"

    /**
     * Formats the address as a standard 48-character user-friendly Base64 string.
     */
    fun toUserFriendly(
        bounceable: Boolean = this.isBounceable,
        urlSafe: Boolean = true,
        testnetOnly: Boolean = this.isTestnetOnly
    ): String {
        val raw = ByteArray(FRIENDLY_BYTE_LENGTH)
        val baseTag = if (bounceable) TAG_BOUNCEABLE else TAG_NON_BOUNCEABLE
        raw[0] = (if (testnetOnly) baseTag or TAG_TESTNET_MASK else baseTag).toByte()
        raw[1] = workchain.toByte()
        hashPart.copyInto(raw, destinationOffset = 2)
        val crc = Crc16.compute(raw, 0, 34)
        raw[34] = ((crc ushr 8) and 0xFF).toByte()
        raw[35] = (crc and 0xFF).toByte()
        return Base64Codec.encode(raw, urlSafe = urlSafe)
    }

    override fun toString(): String = toUserFriendly()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Address) return false
        return workchain == other.workchain && hashPart.contentEquals(other.hashPart)
    }

    override fun hashCode(): Int = 31 * workchain + hashPart.contentHashCode()

    companion object {
        const val HASH_SIZE = 32
        private const val FRIENDLY_BYTE_LENGTH = 36
        private const val TAG_BOUNCEABLE = 0x11
        private const val TAG_NON_BOUNCEABLE = 0x51
        private const val TAG_TESTNET_MASK = 0x80

        fun parse(value: String): Address {
            val trimmed = value.trim()
            require(trimmed.isNotEmpty()) { "Address string cannot be empty" }
            return if (':' in trimmed) {
                parseRaw(trimmed)
            } else {
                parseUserFriendly(trimmed)
            }
        }

        fun parseOrNull(value: String): Address? = try {
            parse(value)
        } catch (_: IllegalArgumentException) {
            null
        }

        fun isValid(value: String): Boolean = parseOrNull(value) != null

        fun parseRaw(raw: String): Address {
            val parts = raw.split(':')
            require(parts.size == 2) { "Invalid raw address format: '$raw'" }
            val wc = parts[0].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid workchain in raw address: '${parts[0]}'")
            val hash = Hex.decode(parts[1])
            require(hash.size == HASH_SIZE) {
                "Raw address hash must be 32 bytes (64 hex chars), got ${hash.size} bytes"
            }
            return Address(workchain = wc, hashPart = hash, isBounceable = true)
        }

        fun parseUserFriendly(friendly: String): Address {
            val bytes = Base64Codec.decode(friendly)
            require(bytes.size == FRIENDLY_BYTE_LENGTH) {
                "User-friendly address must decode to 36 bytes, got ${bytes.size}"
            }

            val expectedCrc = ((bytes[34].toInt() and 0xFF) shl 8) or (bytes[35].toInt() and 0xFF)
            val actualCrc = Crc16.compute(bytes, 0, 34)
            require(actualCrc == expectedCrc) {
                "Address CRC16 mismatch: expected 0x${expectedCrc.toString(16)}, got 0x${actualCrc.toString(16)}"
            }

            val rawTag = bytes[0].toInt() and 0xFF
            val isTestnetOnly = (rawTag and TAG_TESTNET_MASK) != 0
            val tag = rawTag and TAG_TESTNET_MASK.inv()
            val bounceable = when (tag) {
                TAG_BOUNCEABLE -> true
                TAG_NON_BOUNCEABLE -> false
                else -> throw IllegalArgumentException("Unknown address tag: 0x${rawTag.toString(16)}")
            }

            val workchain = bytes[1].toInt() // signed byte: -1 for masterchain, 0 for basechain
            val hash = bytes.copyOfRange(2, 34)
            return Address(
                workchain = workchain,
                hashPart = hash,
                isBounceable = bounceable,
                isTestnetOnly = isTestnetOnly
            )
        }
    }
}

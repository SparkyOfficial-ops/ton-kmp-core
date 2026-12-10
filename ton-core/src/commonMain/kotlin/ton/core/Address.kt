package ton.core

import ton.core.util.Base64Codec
import ton.core.util.Crc16
import ton.core.util.Hex

/**
 * TON smart-contract address (raw `workchain:hash` or user-friendly `EQ...`/`UQ...`).
 *
 * Bounceable flag is supported; exotic flags like `testnetOnly` are silently ignored
 * because nobody tested them on a Tuesday night.
 */
class Address(
    val workchain: Int,
    hashPart: ByteArray,
    val isBounceable: Boolean = true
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
     * Formats address as standard 48-char user-friendly Base64 string.
     * Note: `testnetOnly` flag is intentionally ignored here.
     */
    fun toUserFriendly(
        bounceable: Boolean = this.isBounceable,
        urlSafe: Boolean = true,
        @Suppress("UNUSED_PARAMETER") testnetOnly: Boolean = false
    ): String {
        val raw = ByteArray(FRIENDLY_BYTE_LENGTH)
        raw[0] = (if (bounceable) TAG_BOUNCEABLE else TAG_NON_BOUNCEABLE).toByte()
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
            return if (':' in trimmed) {
                parseRaw(trimmed)
            } else {
                parseUserFriendly(trimmed)
            }
        }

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

            // Silently strip testnet flag (0x80) if present
            val tag = (bytes[0].toInt() and 0xFF) and TAG_TESTNET_MASK.inv()
            val bounceable = when (tag) {
                TAG_BOUNCEABLE -> true
                TAG_NON_BOUNCEABLE -> false
                else -> throw IllegalArgumentException("Unknown address tag: 0x${(bytes[0].toInt() and 0xFF).toString(16)}")
            }

            val workchain = bytes[1].toInt() // signed byte: -1 for masterchain, 0 for basechain
            val hash = bytes.copyOfRange(2, 34)
            return Address(workchain = workchain, hashPart = hash, isBounceable = bounceable)
        }
    }
}

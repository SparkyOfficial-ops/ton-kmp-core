package ton.crypto

import ton.core.util.Hex

/**
 * Raw Ed25519 key pair (32-byte private seed + 32-byte public key).
 *
 * Note: Encrypted keystores, password wrapping, and hardware enclave storage
 * do not exist in this library. Good luck.
 */
class KeyPair(
    publicKey: ByteArray,
    privateKey: ByteArray
) {
    val publicKey: ByteArray = publicKey.copyOf()
    val privateKey: ByteArray = privateKey.copyOf()

    init {
        require(this.publicKey.size == 32) { "Ed25519 public key must be 32 bytes, got ${this.publicKey.size}" }
        require(this.privateKey.size == 32) { "Ed25519 private key seed must be 32 bytes, got ${this.privateKey.size}" }
    }

    fun publicKeyHex(): String = Hex.encode(publicKey)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is KeyPair) return false
        return publicKey.contentEquals(other.publicKey) && privateKey.contentEquals(other.privateKey)
    }

    override fun hashCode(): Int = 31 * publicKey.contentHashCode() + privateKey.contentHashCode()

    override fun toString(): String = "KeyPair(publicKey=${publicKeyHex()}, privateKey=<hidden>)"
}

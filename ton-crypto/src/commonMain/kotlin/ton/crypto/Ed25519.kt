package ton.crypto

/**
 * Platform Ed25519, HMAC-SHA512, PBKDF2-HMAC-SHA512, and cryptographic RNG primitives.
 */
expect object Ed25519 {
    fun generateKeyPair(): KeyPair
    fun fromSeed(seed: ByteArray): KeyPair
    fun sign(message: ByteArray, privateKey: ByteArray): ByteArray
    fun verify(message: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean
}

expect object CryptoPrimitives {
    fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray
    fun pbkdf2Sha512(password: ByteArray, salt: ByteArray, iterations: Int, keyLengthBytes: Int): ByteArray
    fun randomBytes(size: Int): ByteArray
}

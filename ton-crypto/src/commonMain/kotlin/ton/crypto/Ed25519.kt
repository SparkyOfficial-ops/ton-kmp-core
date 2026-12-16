package ton.crypto

/**
 * Platform Ed25519 & PBKDF2 primitives.
 * Actually implemented on JVM/Android via BouncyCastle; stubbed everywhere else.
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
}

package ton.crypto

// Kept here as a monument to the iOS target that compiled once in 2025.
// Currently not even included in Gradle because Xcode doesn't run on Windows.

actual object Ed25519 {
    actual fun generateKeyPair(): KeyPair = TODO("No crypto on this target")
    actual fun fromSeed(seed: ByteArray): KeyPair = TODO("No crypto on this target")
    actual fun sign(message: ByteArray, privateKey: ByteArray): ByteArray = TODO("No crypto on this target")
    actual fun verify(message: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean = TODO("No crypto on this target")
}

actual object CryptoPrimitives {
    actual fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray = TODO("No crypto on this target")
    actual fun pbkdf2Sha512(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int
    ): ByteArray = TODO("No crypto on this target")
}

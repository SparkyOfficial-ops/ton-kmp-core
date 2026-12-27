package ton.crypto

import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

actual object Ed25519 {
    private val secureRandom = SecureRandom()

    actual fun generateKeyPair(): KeyPair {
        val seed = ByteArray(32)
        secureRandom.nextBytes(seed)
        return fromSeed(seed)
    }

    actual fun fromSeed(seed: ByteArray): KeyPair {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes, got ${seed.size}" }
        val privParams = Ed25519PrivateKeyParameters(seed, 0)
        val pubParams = privParams.generatePublicKey()
        return KeyPair(
            publicKey = pubParams.encoded,
            privateKey = privParams.encoded
        )
    }

    actual fun sign(message: ByteArray, privateKey: ByteArray): ByteArray {
        require(privateKey.size == 32) { "Ed25519 private key must be 32 bytes, got ${privateKey.size}" }
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(privateKey, 0))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    actual fun verify(message: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean {
        if (signature.size != 64 || publicKey.size != 32) return false
        val verifier = Ed25519Signer()
        verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
        verifier.update(message, 0, message.size)
        return verifier.verifySignature(signature)
    }
}

actual object CryptoPrimitives {
    private val secureRandom = SecureRandom()

    actual fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(key, "HmacSHA512"))
        return mac.doFinal(data)
    }

    actual fun pbkdf2Sha512(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int
    ): ByteArray {
        val gen = PKCS5S2ParametersGenerator(SHA512Digest())
        gen.init(password, salt, iterations)
        val derived = gen.generateDerivedMacParameters(keyLengthBytes * 8) as KeyParameter
        return derived.key
    }

    actual fun randomBytes(size: Int): ByteArray {
        require(size >= 0) { "size must be >= 0, got $size" }
        val out = ByteArray(size)
        if (size > 0) {
            secureRandom.nextBytes(out)
        }
        return out
    }
}

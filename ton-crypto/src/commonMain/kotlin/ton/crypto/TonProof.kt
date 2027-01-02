package ton.crypto

import ton.core.Address
import ton.core.WalletStateInit
import ton.core.WalletVersion
import ton.core.util.Base64Codec
import ton.core.util.Sha256

/**
 * Domain descriptor from a TonConnect `ton_proof` reply.
 */
data class TonProofDomain(
    val lengthBytes: Int,
    val value: String
) {
    constructor(value: String) : this(
        lengthBytes = value.encodeToByteArray().size,
        value = value
    )
}

/**
 * TonConnect `ton_proof` payload presented by a wallet during authentication.
 */
data class TonProofPayload(
    val address: Address,
    val timestamp: Long,
    val domain: TonProofDomain,
    val payload: String,
    val signatureBase64: String,
    val stateInitBase64: String? = null
)

enum class TonProofFailureReason {
    DOMAIN_LENGTH_MISMATCH,
    DOMAIN_MISMATCH,
    PAYLOAD_MISMATCH,
    EXPIRED,
    TIMESTAMP_IN_FUTURE,
    INVALID_SIGNATURE_FORMAT,
    INVALID_PUBLIC_KEY,
    STATE_INIT_REQUIRED,
    INVALID_STATE_INIT,
    ADDRESS_STATE_INIT_MISMATCH,
    PUBLIC_KEY_MISMATCH,
    SIGNATURE_VERIFICATION_FAILED
}

sealed interface TonProofVerificationResult {
    class Valid(
        val address: Address,
        publicKey: ByteArray,
        val walletVersion: WalletVersion? = null
    ) : TonProofVerificationResult {
        private val _publicKey: ByteArray = publicKey.copyOf()

        val publicKey: ByteArray
            get() = _publicKey.copyOf()

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Valid) return false
            return address == other.address &&
                _publicKey.contentEquals(other._publicKey) &&
                walletVersion == other.walletVersion
        }

        override fun hashCode(): Int {
            var result = address.hashCode()
            result = 31 * result + _publicKey.contentHashCode()
            result = 31 * result + (walletVersion?.hashCode() ?: 0)
            return result
        }

        override fun toString(): String =
            "Valid(address=$address, walletVersion=$walletVersion)"
    }

    data class Invalid(
        val reason: TonProofFailureReason,
        val detail: String
    ) : TonProofVerificationResult
}

/**
 * TonConnect `ton_proof` (v2) message builder, signer, and verifier.
 *
 * Follows the TonConnect specification:
 * - Inner message:
 *   `"ton-proof-item-v2/" || workchain(be32) || hash(32B) || domainLen(le32) || domain(utf8) || timestamp(le64) || payload(utf8)`
 * - Signing digest:
 *   `SHA256(0xffff || "ton-connect" || SHA256(message))`
 */
object TonProof {
    const val PROOF_PREFIX = "ton-proof-item-v2/"
    const val TON_CONNECT_PREFIX = "ton-connect"
    private const val SIGNATURE_SIZE = 64
    private const val PUBLIC_KEY_SIZE = 32

    fun buildMessage(
        address: Address,
        domain: TonProofDomain,
        timestamp: Long,
        payload: String
    ): ByteArray {
        val prefixBytes = PROOF_PREFIX.encodeToByteArray()
        val domainBytes = domain.value.encodeToByteArray()
        val payloadBytes = payload.encodeToByteArray()

        val totalSize = prefixBytes.size + 4 + Address.HASH_SIZE + 4 + domainBytes.size + 8 + payloadBytes.size
        val out = ByteArray(totalSize)
        var offset = 0

        prefixBytes.copyInto(out, offset)
        offset += prefixBytes.size

        writeInt32BigEndian(out, offset, address.workchain)
        offset += 4

        address.hashPart.copyInto(out, offset)
        offset += Address.HASH_SIZE

        writeInt32LittleEndian(out, offset, domain.lengthBytes)
        offset += 4

        domainBytes.copyInto(out, offset)
        offset += domainBytes.size

        writeInt64LittleEndian(out, offset, timestamp)
        offset += 8

        payloadBytes.copyInto(out, offset)
        return out
    }

    fun buildSigningHash(
        address: Address,
        domain: TonProofDomain,
        timestamp: Long,
        payload: String
    ): ByteArray {
        val innerHash = Sha256.digest(buildMessage(address, domain, timestamp, payload))
        val connectBytes = TON_CONNECT_PREFIX.encodeToByteArray()
        val envelope = ByteArray(2 + connectBytes.size + innerHash.size)
        envelope[0] = 0xFF.toByte()
        envelope[1] = 0xFF.toByte()
        connectBytes.copyInto(envelope, 2)
        innerHash.copyInto(envelope, 2 + connectBytes.size)
        return Sha256.digest(envelope)
    }

    /**
     * Signs a `ton_proof` payload with [keyPair] and returns a ready-to-verify [TonProofPayload].
     */
    fun sign(
        keyPair: KeyPair,
        address: Address,
        domain: TonProofDomain,
        timestamp: Long,
        payload: String,
        stateInitBase64: String? = null
    ): TonProofPayload {
        val digest = buildSigningHash(address, domain, timestamp, payload)
        val sig = Ed25519.sign(digest, keyPair.privateKey)
        return TonProofPayload(
            address = address,
            timestamp = timestamp,
            domain = domain,
            payload = payload,
            signatureBase64 = Base64Codec.encode(sig, urlSafe = false),
            stateInitBase64 = stateInitBase64
        )
    }

    /**
     * Verifies a TonConnect `ton_proof` payload.
     *
     * Key resolution:
     * - When [TonProofPayload.stateInitBase64] is present, parses it as a standard wallet
     *   `StateInit` (`v2r1` to `v5r1`), verifies that `StateInit.hash == proof.address.hashPart`,
     *   extracts the embedded Ed25519 public key, and (if [publicKey] was also provided) verifies
     *   that both keys match.
     * - When `stateInitBase64` is absent (and [requireStateInit] is false), verifies using the
     *   caller-supplied [publicKey] (for example, fetched via on-chain `get_public_key`).
     */
    fun verify(
        proof: TonProofPayload,
        expectedDomain: String? = null,
        expectedPayload: String? = null,
        publicKey: ByteArray? = null,
        nowEpochSeconds: Long? = null,
        maxAgeSeconds: Long = 300L,
        maxFutureSkewSeconds: Long = 60L,
        requireStateInit: Boolean = false
    ): TonProofVerificationResult {
        val domainUtf8Len = proof.domain.value.encodeToByteArray().size
        if (proof.domain.lengthBytes != domainUtf8Len) {
            return TonProofVerificationResult.Invalid(
                reason = TonProofFailureReason.DOMAIN_LENGTH_MISMATCH,
                detail = "Domain lengthBytes (${proof.domain.lengthBytes}) does not match UTF-8 byte length ($domainUtf8Len)"
            )
        }

        if (expectedDomain != null && !proof.domain.value.equals(expectedDomain, ignoreCase = true)) {
            return TonProofVerificationResult.Invalid(
                reason = TonProofFailureReason.DOMAIN_MISMATCH,
                detail = "Expected domain '$expectedDomain', got '${proof.domain.value}'"
            )
        }

        if (expectedPayload != null && proof.payload != expectedPayload) {
            return TonProofVerificationResult.Invalid(
                reason = TonProofFailureReason.PAYLOAD_MISMATCH,
                detail = "Proof payload does not match expected challenge"
            )
        }

        if (nowEpochSeconds != null) {
            if (proof.timestamp > nowEpochSeconds + maxFutureSkewSeconds) {
                return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.TIMESTAMP_IN_FUTURE,
                    detail = "Proof timestamp ${proof.timestamp} is ahead of current time $nowEpochSeconds"
                )
            }
            if (nowEpochSeconds - proof.timestamp > maxAgeSeconds) {
                return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.EXPIRED,
                    detail = "Proof timestamp ${proof.timestamp} is older than ${maxAgeSeconds}s"
                )
            }
        }

        val signature = runCatching { Base64Codec.decode(proof.signatureBase64) }.getOrNull()
        if (signature == null || signature.size != SIGNATURE_SIZE) {
            return TonProofVerificationResult.Invalid(
                reason = TonProofFailureReason.INVALID_SIGNATURE_FORMAT,
                detail = "Signature must decode to $SIGNATURE_SIZE bytes"
            )
        }

        val resolvedKey: ByteArray
        val resolvedVersion: WalletVersion?

        if (proof.stateInitBase64 != null) {
            val stateInit = WalletStateInit.fromBase64OrNull(proof.stateInitBase64)
                ?: return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.INVALID_STATE_INIT,
                    detail = "Failed to parse wallet StateInit BoC or unsupported wallet version"
                )
            if (!stateInit.matchesAddress(proof.address)) {
                return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.ADDRESS_STATE_INIT_MISMATCH,
                    detail = "StateInit hash does not match proof address ${proof.address.toRaw()}"
                )
            }
            if (publicKey != null && !stateInit.matchesPublicKey(publicKey)) {
                return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.PUBLIC_KEY_MISMATCH,
                    detail = "Provided publicKey does not match public key embedded in StateInit"
                )
            }
            resolvedKey = stateInit.publicKey
            resolvedVersion = stateInit.version
        } else {
            if (requireStateInit) {
                return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.STATE_INIT_REQUIRED,
                    detail = "stateInitBase64 is required for key binding"
                )
            }
            if (publicKey == null || publicKey.size != PUBLIC_KEY_SIZE) {
                return TonProofVerificationResult.Invalid(
                    reason = TonProofFailureReason.INVALID_PUBLIC_KEY,
                    detail = "A 32-byte publicKey is required when stateInitBase64 is absent"
                )
            }
            resolvedKey = publicKey
            resolvedVersion = null
        }

        val digest = buildSigningHash(
            address = proof.address,
            domain = proof.domain,
            timestamp = proof.timestamp,
            payload = proof.payload
        )
        if (!Ed25519.verify(digest, signature, resolvedKey)) {
            return TonProofVerificationResult.Invalid(
                reason = TonProofFailureReason.SIGNATURE_VERIFICATION_FAILED,
                detail = "Ed25519 signature verification failed"
            )
        }

        return TonProofVerificationResult.Valid(
            address = proof.address,
            publicKey = resolvedKey,
            walletVersion = resolvedVersion
        )
    }

    private fun writeInt32BigEndian(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = ((value ushr 24) and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeInt32LittleEndian(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeInt64LittleEndian(dst: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            dst[offset + i] = ((value ushr (i * 8)) and 0xFFL).toByte()
        }
    }
}

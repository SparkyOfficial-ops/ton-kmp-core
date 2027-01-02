package ton.crypto

import ton.core.Address
import ton.core.Boc
import ton.core.Cell
import ton.core.WalletVersion
import ton.core.toBocBase64
import ton.core.util.Hex
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TonProofTest {

    // Official Wallet v4r2 code BoC.
    private val v4r2CodeBoc =
        "te6ccgECFAEAAtQAART/APSkE/S88sgLAQIBIAIDAgFIBAUE+PKDCNcYINMf0x/THwL4I7vyZO1E0NMf0x/T//QE0VFDuvKhUVG68qIF+QFUEGT5EPKj+AAkpMjLH1JAyx9SMMv/UhD0AMntVPgPAdMHIcAAn2xRkyDXSpbTB9QC+wDoMOAhwAHjACHAAuMAAcADkTDjDQOkyMsfEssfy/8QERITAubQAdDTAyFxsJJfBOAi10nBIJJfBOAC0x8hghBwbHVnvSKCEGRzdHK9sJJfBeAD+kAwIPpEAcjKB8v/ydDtRNCBAUDXIfQEMFyBAQj0Cm+hMbOSXwfgBdM/yCWCEHBsdWe6kjgw4w0DghBkc3RyupJfBuMNBgcCASAICQB4AfoA9AQw+CdvIjBQCqEhvvLgUIIQcGx1Z4MesXCAGFAEywUmzxZY+gIZ9ADLaRfLH1Jgyz8gyYBA+wAGAIpQBIEBCPRZMO1E0IEBQNcgyAHPFvQAye1UAXKwjiOCEGRzdHKDHrFwgBhQBcsFUAPPFiP6AhPLassfyz/JgED7AJJfA+ICASAKCwBZvSQrb2omhAgKBrkPoCGEcNQICEekk30pkQzmkD6f+YN4EoAbeBAUiYcVnzGEAgFYDA0AEbjJftRNDXCx+AA9sp37UTQgQFA1yH0BDACyMoHy//J0AGBAQj0Cm+hMYAIBIA4PABmtznaiaEAga5Drhf/AABmvHfaiaEAQa5DrhY/AAG7SB/oA1NQi+QAFyMoHFcv/ydB3dIAYyMsFywIizxZQBfoCFMtrEszMyXP7AMhAFIEBCPRR8qcCAHCBAQjXGPoA0z/IVCBHgQEI9FHyp4IQbm90ZXB0gBjIywXLAlAGzxZQBPoCFMtqEssfyz/Jc/sAAgBsgQEI1xj6ANM/MFIkgQEI9Fnyp4IQZHN0cnB0gBjIywXLAlAFzxZQA/oCE8tqyx8Syz/Jc/sAAAr0AMntVA=="

    private fun buildV4r2StateInit(publicKey: ByteArray, subwalletId: Long = 698_983_191L): Cell {
        val code = Boc.fromBase64(v4r2CodeBoc)
        val data = Cell.build {
            storeUint(0L, 32)
            storeUint(subwalletId, 32)
            storeBytes(publicKey)
            storeBit(false)
        }
        return Cell.build {
            storeBit(false)
            storeBit(false)
            storeBit(true)
            storeRef(code)
            storeBit(true)
            storeRef(data)
            storeBit(false)
        }
    }

    @Test
    fun buildsSpecCompliantBinaryMessageLayout() {
        val address = Address(workchain = -1, hashPart = ByteArray(32) { 0xAB.toByte() })
        val domain = TonProofDomain("dapp.ton.org")
        val timestamp = 0x0102030405060708L
        val payload = "nonce-42"

        val message = TonProof.buildMessage(address, domain, timestamp, payload)

        // Prefix: 18 bytes "ton-proof-item-v2/"
        assertEquals("ton-proof-item-v2/", message.copyOfRange(0, 18).decodeToString())
        // Workchain -1 as big-endian int32: FF FF FF FF
        assertEquals("ffffffff", Hex.encode(message.copyOfRange(18, 22)))
        // Address hash: 32 bytes of 0xAB
        assertContentEquals(ByteArray(32) { 0xAB.toByte() }, message.copyOfRange(22, 54))
        // Domain lengthBytes (12 = 0x0c) as little-endian uint32: 0c 00 00 00
        assertEquals("0c000000", Hex.encode(message.copyOfRange(54, 58)))
        // Domain UTF-8
        assertEquals("dapp.ton.org", message.copyOfRange(58, 70).decodeToString())
        // Timestamp as little-endian uint64: 08 07 06 05 04 03 02 01
        assertEquals("0807060504030201", Hex.encode(message.copyOfRange(70, 78)))
        // Payload UTF-8
        assertEquals("nonce-42", message.copyOfRange(78, message.size).decodeToString())
    }

    @Test
    fun verifiesSignedProofWithStateInitKeyBinding() {
        val keyPair = Ed25519.fromSeed(ByteArray(32) { (it + 7).toByte() })
        val stateInit = buildV4r2StateInit(keyPair.publicKey)
        val address = Address(workchain = 0, hashPart = stateInit.hash())
        val domain = TonProofDomain("app.example.com")
        val now = 1_798_900_000L

        val proof = TonProof.sign(
            keyPair = keyPair,
            address = address,
            domain = domain,
            timestamp = now - 30L,
            payload = "login-challenge-99",
            stateInitBase64 = stateInit.toBocBase64()
        )

        val result = TonProof.verify(
            proof = proof,
            expectedDomain = "APP.EXAMPLE.COM",
            expectedPayload = "login-challenge-99",
            nowEpochSeconds = now,
            requireStateInit = true
        )

        val valid = assertIs<TonProofVerificationResult.Valid>(result)
        assertEquals(address, valid.address)
        assertEquals(WalletVersion.V4R2, valid.walletVersion)
        assertContentEquals(keyPair.publicKey, valid.publicKey)
    }

    @Test
    fun rejectsAddressStateInitMismatchAndWrongPublicKey() {
        val alice = Ed25519.fromSeed(ByteArray(32) { 0x01 })
        val bob = Ed25519.fromSeed(ByteArray(32) { 0x02 })
        val aliceStateInit = buildV4r2StateInit(alice.publicKey)
        val bobAddress = Address(workchain = 0, hashPart = buildV4r2StateInit(bob.publicKey).hash())
        val domain = TonProofDomain("app.example.com")

        // Alice signs for Bob's address while attaching Alice's StateInit.
        val forgedProof = TonProof.sign(
            keyPair = alice,
            address = bobAddress,
            domain = domain,
            timestamp = 1_798_900_000L,
            payload = "nonce",
            stateInitBase64 = aliceStateInit.toBocBase64()
        )
        val mismatch = assertIs<TonProofVerificationResult.Invalid>(TonProof.verify(forgedProof))
        assertEquals(TonProofFailureReason.ADDRESS_STATE_INIT_MISMATCH, mismatch.reason)

        // Valid StateInit + address, but caller-provided publicKey disagrees.
        val aliceAddress = Address(workchain = 0, hashPart = aliceStateInit.hash())
        val validProof = TonProof.sign(
            keyPair = alice,
            address = aliceAddress,
            domain = domain,
            timestamp = 1_798_900_000L,
            payload = "nonce",
            stateInitBase64 = aliceStateInit.toBocBase64()
        )
        val keyMismatch = assertIs<TonProofVerificationResult.Invalid>(
            TonProof.verify(validProof, publicKey = bob.publicKey)
        )
        assertEquals(TonProofFailureReason.PUBLIC_KEY_MISMATCH, keyMismatch.reason)
    }

    @Test
    fun rejectsDomainPayloadTimestampAndSignatureFailures() {
        val keyPair = Ed25519.fromSeed(ByteArray(32) { 0x33 })
        val address = Address(workchain = 0, hashPart = ByteArray(32) { 0x44 })
        val now = 1_798_900_000L
        val proof = TonProof.sign(
            keyPair = keyPair,
            address = address,
            domain = TonProofDomain("shop.ton"),
            timestamp = now,
            payload = "challenge-1"
        )

        // Works with explicit publicKey when stateInit is omitted.
        val ok = assertIs<TonProofVerificationResult.Valid>(
            TonProof.verify(proof, expectedDomain = "shop.ton", expectedPayload = "challenge-1", publicKey = keyPair.publicKey, nowEpochSeconds = now)
        )
        assertEquals(null, ok.walletVersion)

        // Requires stateInit when requireStateInit = true.
        assertEquals(
            TonProofFailureReason.STATE_INIT_REQUIRED,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof, publicKey = keyPair.publicKey, requireStateInit = true)
            ).reason
        )

        // Domain lengthBytes spoofing.
        assertEquals(
            TonProofFailureReason.DOMAIN_LENGTH_MISMATCH,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof.copy(domain = TonProofDomain(lengthBytes = 99, value = "shop.ton")), publicKey = keyPair.publicKey)
            ).reason
        )

        // Wrong expected domain.
        assertEquals(
            TonProofFailureReason.DOMAIN_MISMATCH,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof, expectedDomain = "other.ton", publicKey = keyPair.publicKey)
            ).reason
        )

        // Wrong expected payload.
        assertEquals(
            TonProofFailureReason.PAYLOAD_MISMATCH,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof, expectedPayload = "challenge-2", publicKey = keyPair.publicKey)
            ).reason
        )

        // Expired proof.
        assertEquals(
            TonProofFailureReason.EXPIRED,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof, publicKey = keyPair.publicKey, nowEpochSeconds = now + 301L, maxAgeSeconds = 300L)
            ).reason
        )

        // Future timestamp beyond skew.
        assertEquals(
            TonProofFailureReason.TIMESTAMP_IN_FUTURE,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof, publicKey = keyPair.publicKey, nowEpochSeconds = now - 120L, maxFutureSkewSeconds = 60L)
            ).reason
        )

        // Tampered payload fails Ed25519 signature check.
        assertEquals(
            TonProofFailureReason.SIGNATURE_VERIFICATION_FAILED,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof.copy(payload = "tampered"), publicKey = keyPair.publicKey)
            ).reason
        )

        // Malformed signature base64.
        assertEquals(
            TonProofFailureReason.INVALID_SIGNATURE_FORMAT,
            assertIs<TonProofVerificationResult.Invalid>(
                TonProof.verify(proof.copy(signatureBase64 = "AAAA"), publicKey = keyPair.publicKey)
            ).reason
        )
    }
}

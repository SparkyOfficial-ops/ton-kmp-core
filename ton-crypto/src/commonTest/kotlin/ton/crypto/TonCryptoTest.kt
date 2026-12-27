package ton.crypto

import ton.core.util.Hex
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TonCryptoTest {

    @Test
    fun ed25519SignAndVerifyRoundTrip() {
        val kp = Ed25519.generateKeyPair()
        val payload = "ton-kmp-core ed25519 test message".encodeToByteArray()

        val sig = Ed25519.sign(payload, kp.privateKey)
        assertEquals(64, sig.size)
        assertTrue(Ed25519.verify(payload, sig, kp.publicKey))

        val tampered = payload.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertFalse(Ed25519.verify(tampered, sig, kp.publicKey))
    }

    @Test
    fun ed25519MatchesRfc8032TestVectors() {
        // RFC 8032 Section 7.1 TEST 1 (empty message)
        val seed1 = Hex.decode("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val expectedPub1 = Hex.decode("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val expectedSig1 = Hex.decode(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        )
        val kp1 = Ed25519.fromSeed(seed1)
        assertContentEquals(expectedPub1, kp1.publicKey)
        val sig1 = Ed25519.sign(ByteArray(0), kp1.privateKey)
        assertContentEquals(expectedSig1, sig1)
        assertTrue(Ed25519.verify(ByteArray(0), sig1, kp1.publicKey))

        // RFC 8032 Section 7.1 TEST 2 (1-byte message 0x72)
        val seed2 = Hex.decode("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb")
        val expectedPub2 = Hex.decode("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val expectedSig2 = Hex.decode(
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"
        )
        val kp2 = Ed25519.fromSeed(seed2)
        assertContentEquals(expectedPub2, kp2.publicKey)
        val msg2 = byteArrayOf(0x72)
        val sig2 = Ed25519.sign(msg2, kp2.privateKey)
        assertContentEquals(expectedSig2, sig2)
        assertTrue(Ed25519.verify(msg2, sig2, kp2.publicKey))

        // RFC 8032 Section 7.1 TEST 3 (2-byte message 0xaf82)
        val seed3 = Hex.decode("c5aa8df43f9f837bedb7442f31dcb7b166d38535076f094b85ce3a2e0b4458f7")
        val expectedPub3 = Hex.decode("fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025")
        val expectedSig3 = Hex.decode(
            "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac" +
                "18ff9b538d16f290ae67f760984dc6594a7c15e9716ed28dc027beceea1ec40a"
        )
        val kp3 = Ed25519.fromSeed(seed3)
        assertContentEquals(expectedPub3, kp3.publicKey)
        val msg3 = Hex.decode("af82")
        val sig3 = Ed25519.sign(msg3, kp3.privateKey)
        assertContentEquals(expectedSig3, sig3)
        assertTrue(Ed25519.verify(msg3, sig3, kp3.publicKey))
    }

    @Test
    fun mnemonicParseDeriveAndValidate() {
        val phrase = "abandon ability able about above absent absorb abstract absurd abuse access accident " +
            "account accuse achieve acid acoustic acquire across act action actor actress actual"
        val kp1 = Mnemonic.toKeyPair(phrase)
        val kp2 = Mnemonic.toKeyPair(phrase.uppercase())
        assertEquals(kp1, kp2)
        assertEquals(32, kp1.publicKey.size)
        assertEquals(32, kp1.privateKey.size)

        assertFailsWith<IllegalArgumentException> {
            Mnemonic.parse("abandon abandon notarealword")
        }
        assertFailsWith<IllegalArgumentException> {
            Mnemonic.validateWords(List(23) { "abandon" } + "notabip39word")
        }
    }

    @Test
    fun mnemonicGenerateProducesValidTonSeedPhrase() {
        val words = Mnemonic.generate()
        assertEquals(Mnemonic.WORD_COUNT, words.size)
        Mnemonic.validateWords(words)
        assertTrue(Mnemonic.isBasicSeed(words))
        assertFalse(Mnemonic.isPasswordNeeded(words))
        assertTrue(Mnemonic.isValid(words))

        val kp = Mnemonic.toKeyPair(words)
        val msg = "wallet init".encodeToByteArray()
        val sig = Ed25519.sign(msg, kp.privateKey)
        assertTrue(Ed25519.verify(msg, sig, kp.publicKey))
    }
}

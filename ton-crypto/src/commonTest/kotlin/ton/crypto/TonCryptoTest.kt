package ton.crypto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TonCryptoTest {

    @Test
    fun ed25519SignAndVerify() {
        val kp = Ed25519.generateKeyPair()
        val payload = "ton-kmp-core tuesday night transfer".encodeToByteArray()

        val sig = Ed25519.sign(payload, kp.privateKey)
        assertEquals(64, sig.size)
        assertTrue(Ed25519.verify(payload, sig, kp.publicKey))

        val tampered = payload.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertFalse(Ed25519.verify(tampered, sig, kp.publicKey))
    }

    @Test
    fun mnemonic24WordsDerivesSeedAndRejectsBadWords() {
        val phrase = List(24) { "abandon" }.joinToString(" ")
        val kp1 = Mnemonic.toKeyPair(phrase)
        val kp2 = Mnemonic.toKeyPair(phrase)
        assertEquals(kp1, kp2)

        assertFailsWith<IllegalArgumentException> {
            Mnemonic.parse("abandon abandon notarealword")
        }
        assertFailsWith<IllegalArgumentException> {
            Mnemonic.validateWords(List(23) { "abandon" } + "definitelynotbip39")
        }
    }
}

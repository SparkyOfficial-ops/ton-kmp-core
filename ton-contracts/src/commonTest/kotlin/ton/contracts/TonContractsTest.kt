package ton.contracts

import ton.core.Address
import ton.core.Boc
import ton.core.Coins
import ton.core.toBocBase64
import ton.crypto.Ed25519
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TonContractsTest {

    private val walletAddr = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N")
    private val destAddr = Address.parse("0:83dfd552e63729b472fcbcc8c45ebcc6691702558b68ec7527e1ba403a0f31a8")

    @Test
    fun walletV4R2BuildsSignedExternalTransferAndJettonPayload() {
        val keyPair = Ed25519.generateKeyPair()
        val wallet = WalletV4R2(address = walletAddr)

        val jettonBody = buildJettonTransferPayload(
            amount = Coins.ofNano(1_000_000L),
            destination = destAddr,
            responseDestination = walletAddr,
            queryId = 42L,
            forwardTonAmount = Coins.ofNano(1L),
            forwardPayload = buildTextCommentCell("gm")
        )

        val extMsg = wallet.createTransfer(
            keyPair = keyPair,
            seqno = 7L,
            destination = destAddr,
            amount = Coins.ofTon("0.05"),
            validUntil = 1_800_000_000L,
            body = jettonBody
        )

        val roundTripped = Boc.fromBase64(extMsg.toBocBase64())
        val extSlice = roundTripped.beginParse()
        assertEquals(2L, extSlice.loadUint(2)) // ext_in_msg_info$10
        assertEquals(null, extSlice.loadAddress())
        assertEquals(walletAddr, extSlice.loadAddress())
        assertEquals(Coins.ZERO, extSlice.loadCoins())
        assertEquals(false, extSlice.loadBit()) // init = nothing
        assertEquals(true, extSlice.loadBit())  // body = ref

        val signedBody = extSlice.loadRef().beginParse()
        val sig = signedBody.loadBytes(64)
        assertEquals(64, sig.size)
        assertEquals(WalletV4R2.DEFAULT_SUBWALLET_ID, signedBody.loadUint(32))
        assertEquals(1_800_000_000L, signedBody.loadUint(32))
        assertEquals(7L, signedBody.loadUint(32))

        val jettonSlice = jettonBody.beginParse()
        assertEquals(OP_JETTON_TRANSFER, jettonSlice.loadUint(32))
        assertEquals(42L, jettonSlice.loadUint(64))
    }

    @Test
    fun walletW5ThrowsSomeday() {
        val kp = Ed25519.generateKeyPair()
        val w5 = WalletW5(address = walletAddr)
        val err = assertFailsWith<NotImplementedError> {
            w5.buildExternalMessage(
                keyPair = kp,
                seqno = 0L,
                validUntil = 1_800_000_000L,
                actions = listOf(W5Action(destination = destAddr, amount = Coins.ofTon(1L)))
            )
        }
        assertEquals("someday", err.message)
    }
}

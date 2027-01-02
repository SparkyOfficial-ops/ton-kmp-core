package ton.contracts

import ton.core.Address
import ton.core.Boc
import ton.core.Cell
import ton.core.Coins
import ton.core.WalletStateInit
import ton.core.WalletVersion
import ton.core.toBocBase64
import ton.core.util.Hex
import ton.crypto.Ed25519
import ton.crypto.TonProof
import ton.crypto.TonProofDomain
import ton.crypto.TonProofVerificationResult
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TonContractsTest {

    private val destAddr = Address.parse("0:83dfd552e63729b472fcbcc8c45ebcc6691702558b68ec7527e1ba403a0f31a8")

    @Test
    fun walletV4R2CodeHashMatchesCanonicalMainnetHash() {
        assertEquals(
            "feb5ff6820e2ff0d9483e7e0d62c817d846789fb4ae580c878866d959dabd5c0",
            Hex.encode(WalletV4R2.code().hash())
        )
    }

    @Test
    fun walletV4R2DerivesAddressAttachesStateInitOnSeqnoZeroAndSignsMultiMessage() {
        val keyPair = Ed25519.fromSeed(ByteArray(32) { it.toByte() })
        val wallet = WalletV4R2.fromPublicKey(keyPair.publicKey)
        assertEquals(WalletV4R2.deriveAddress(keyPair.publicKey), wallet.address)

        // seqno = 0 attaches StateInit and supports up to 4 messages
        val messages = (1..4).map { idx ->
            WalletMessage(
                destination = destAddr,
                amount = Coins.ofNano(idx * 100_000_000L),
                body = buildTextCommentCell("payment #$idx")
            )
        }
        val deployMsg = wallet.createTransfer(
            keyPair = keyPair,
            seqno = 0L,
            validUntil = 1_900_000_000L,
            messages = messages
        )

        val roundTripped = Boc.fromBase64(deployMsg.toBocBase64())
        val extSlice = roundTripped.beginParse()
        assertEquals(2L, extSlice.loadUint(2)) // ext_in_msg_info$10
        assertEquals(null, extSlice.loadAddress())
        assertEquals(wallet.address, extSlice.loadAddress())
        assertEquals(Coins.ZERO, extSlice.loadCoins())
        assertTrue(extSlice.loadBit()) // init = just
        assertTrue(extSlice.loadBit()) // init stored as ref
        val attachedInit = extSlice.loadRef()
        assertContentEquals(wallet.stateInit!!.hash(), attachedInit.hash())
        assertTrue(extSlice.loadBit()) // body = ref

        val signedBodyCell = extSlice.loadRef()
        val signedBody = signedBodyCell.beginParse()
        val signature = signedBody.loadBytes(64)
        val remainingPayloadBits = signedBody.loadBits(signedBody.remainingBits)
        val reconstructedSigning = Cell.build {
            storeBits(remainingPayloadBits)
            signedBodyCell.refs.forEach { storeRef(it) }
        }
        assertTrue(Ed25519.verify(reconstructedSigning.hash(), signature, keyPair.publicKey))

        val payloadSlice = reconstructedSigning.beginParse()
        assertEquals(WalletV4R2.DEFAULT_SUBWALLET_ID, payloadSlice.loadUint(32))
        assertEquals(1_900_000_000L, payloadSlice.loadUint(32))
        assertEquals(0L, payloadSlice.loadUint(32))
        assertEquals(0L, payloadSlice.loadUint(8)) // op = 0
        assertEquals(4, reconstructedSigning.refs.size)

        // seqno > 0 omits StateInit by default
        val regularMsg = wallet.createTransfer(
            keyPair = keyPair,
            seqno = 7L,
            destination = destAddr,
            amount = Coins.ofTon("0.05"),
            validUntil = 1_900_000_000L
        )
        val regSlice = regularMsg.beginParse()
        regSlice.loadUint(2)
        regSlice.loadAddress()
        regSlice.loadAddress()
        regSlice.loadCoins()
        assertFalse(regSlice.loadBit()) // init = nothing

        // Reject 0 or 5 messages
        assertFailsWith<IllegalArgumentException> {
            wallet.createTransfer(keyPair, seqno = 1L, validUntil = 1_900_000_000L, messages = emptyList())
        }
        assertFailsWith<IllegalArgumentException> {
            wallet.createTransfer(
                keyPair,
                seqno = 1L,
                validUntil = 1_900_000_000L,
                messages = List(5) { WalletMessage(destination = destAddr, amount = Coins.ofNano(1L)) }
            )
        }
    }

    @Test
    fun walletW5CodeIdsAddressAndSignedBatchTransfer() {
        val code = WalletW5.code()
        val decodedCode = Boc.deserialize(Boc.serialize(code))
        assertContentEquals(code.hash(), decodedCode.hash())

        assertEquals(WalletW5.DEFAULT_WALLET_ID, WalletW5.computeWalletId(WalletW5.MAINNET_GLOBAL_ID, 0, 0))
        assertEquals(2_147_483_645L, WalletW5.computeWalletId(WalletW5.TESTNET_GLOBAL_ID, 0, 0))

        val keyPair = Ed25519.fromSeed(ByteArray(32) { (it + 1).toByte() })
        val v4 = WalletV4R2.fromPublicKey(keyPair.publicKey)
        val w5 = WalletW5.fromPublicKey(keyPair.publicKey, networkGlobalId = WalletW5.TESTNET_GLOBAL_ID)
        assertNotEquals(v4.address, w5.address)

        val actions = (1..6).map { i ->
            W5Action(
                destination = destAddr,
                amount = Coins.ofNano(i * 50_000_000L),
                body = buildTextCommentCell("batch item $i")
            )
        }

        val extMsg = w5.buildExternalMessage(
            keyPair = keyPair,
            seqno = 0L,
            validUntil = 1_900_000_000L,
            actions = actions
        )

        val roundTripped = Boc.fromBase64(extMsg.toBocBase64())
        val extSlice = roundTripped.beginParse()
        assertEquals(2L, extSlice.loadUint(2))
        assertEquals(null, extSlice.loadAddress())
        assertEquals(w5.address, extSlice.loadAddress())
        assertEquals(Coins.ZERO, extSlice.loadCoins())
        assertTrue(extSlice.loadBit()) // init = just
        assertTrue(extSlice.loadBit()) // init = ref
        assertContentEquals(w5.stateInit!!.hash(), extSlice.loadRef().hash())
        assertTrue(extSlice.loadBit()) // body = ref

        val signedBodyCell = extSlice.loadRef()
        val bodySlice = signedBodyCell.beginParse()
        val payloadBitCount = bodySlice.remainingBits - 512
        val payloadBits = bodySlice.loadBits(payloadBitCount)
        val signature = bodySlice.loadBytes(64)
        assertEquals(0, bodySlice.remainingBits)
        assertEquals(1, bodySlice.remainingRefs)

        val signingCell = Cell.build {
            storeBits(payloadBits)
            signedBodyCell.refs.forEach { storeRef(it) }
        }
        assertTrue(Ed25519.verify(signingCell.hash(), signature, keyPair.publicKey))

        // Verify chained OutList depth equals number of actions
        val sSlice = signingCell.beginParse()
        assertEquals(0x7369_676eL, sSlice.loadUint(32))
        assertEquals(w5.walletId, sSlice.loadUint(32))
        assertEquals(1_900_000_000L, sSlice.loadUint(32))
        assertEquals(0L, sSlice.loadUint(32))
        assertTrue(sSlice.loadBit()) // has out actions
        var node = sSlice.loadRef()
        var count = 0
        while (node.refs.isNotEmpty()) {
            val nSlice = node.beginParse()
            val prev = nSlice.loadRef()
            assertEquals(0x0ec3_c86dL, nSlice.loadUint(32))
            val mode = nSlice.loadUint(8).toInt()
            assertTrue((mode and SendMode.IGNORE_ERRORS) != 0)
            nSlice.loadRef() // internal message
            node = prev
            count++
        }
        assertEquals(6, count)

        // Reject 0 or 256 actions
        assertFailsWith<IllegalArgumentException> {
            w5.buildExternalMessage(keyPair, seqno = 1L, validUntil = 1_900_000_000L, actions = emptyList())
        }
        assertFailsWith<IllegalArgumentException> {
            w5.buildExternalMessage(
                keyPair,
                seqno = 1L,
                validUntil = 1_900_000_000L,
                actions = List(256) { W5Action(destination = destAddr, amount = Coins.ofNano(1L)) }
            )
        }
    }

    @Test
    fun jettonTransferBurnAndLongCommentPayloads() {
        val longComment = "Invoice #9001: ".repeat(15) // > 123 bytes
        val commentCell = buildTextCommentCell(longComment)
        assertTrue(commentCell.refs.isNotEmpty())
        val cSlice = commentCell.beginParse()
        assertEquals(OP_TEXT_COMMENT, cSlice.loadUint(32))
        assertEquals(longComment, cSlice.loadStringTail())

        val transferCell = buildJettonTransferPayload(
            amount = Coins.ofNano("100000000000000000000"),
            destination = destAddr,
            responseDestination = destAddr,
            queryId = 42L,
            forwardTonAmount = Coins.ofNano(1L),
            forwardPayload = commentCell
        )
        val tSlice = transferCell.beginParse()
        assertEquals(OP_JETTON_TRANSFER, tSlice.loadUint(32))
        assertEquals(42L, tSlice.loadUint(64))
        assertEquals(Coins.ofNano("100000000000000000000"), tSlice.loadCoins())
        assertEquals(destAddr, tSlice.loadAddress())
        assertEquals(destAddr, tSlice.loadAddress())
        assertEquals(null, tSlice.loadMaybeRef())
        assertEquals(Coins.ofNano(1L), tSlice.loadCoins())
        assertTrue(tSlice.loadBit())
        assertContentEquals(commentCell.hash(), tSlice.loadRef().hash())
        tSlice.endParse()

        val burnCell = buildJettonBurnPayload(
            amount = Coins.ofNano(500_000L),
            responseDestination = destAddr,
            queryId = 99L
        )
        val bSlice = burnCell.beginParse()
        assertEquals(OP_JETTON_BURN, bSlice.loadUint(32))
        assertEquals(99L, bSlice.loadUint(64))
        assertEquals(Coins.ofNano(500_000L), bSlice.loadCoins())
        assertEquals(destAddr, bSlice.loadAddress())
        assertEquals(null, bSlice.loadMaybeRef())
        bSlice.endParse()
    }

    @Test
    fun walletV4r2AndW5StateInitBindKeysForTonProofVerification() {
        val keyPair = Ed25519.fromSeed(ByteArray(32) { (it + 13).toByte() })
        val v4 = WalletV4R2.fromPublicKey(keyPair.publicKey)
        val w5 = WalletW5.fromPublicKey(keyPair.publicKey, networkGlobalId = WalletW5.TESTNET_GLOBAL_ID)

        val parsedV4 = WalletStateInit.parse(v4.stateInit!!)
        assertEquals(WalletVersion.V4R2, parsedV4.version)
        assertEquals(v4.subwalletId, parsedV4.subwalletId)
        assertContentEquals(keyPair.publicKey, parsedV4.publicKey)
        assertTrue(parsedV4.matchesAddress(v4.address))

        val parsedW5 = WalletStateInit.parse(w5.stateInit!!)
        assertEquals(WalletVersion.V5R1, parsedW5.version)
        assertEquals(w5.walletId, parsedW5.subwalletId)
        assertContentEquals(keyPair.publicKey, parsedW5.publicKey)
        assertTrue(parsedW5.matchesAddress(w5.address))

        val now = 1_798_905_000L
        val w5Proof = TonProof.sign(
            keyPair = keyPair,
            address = w5.address,
            domain = TonProofDomain("dapp.example.com"),
            timestamp = now,
            payload = "w5-session-nonce",
            stateInitBase64 = w5.stateInit!!.toBocBase64()
        )
        val verified = assertIs<TonProofVerificationResult.Valid>(
            TonProof.verify(
                proof = w5Proof,
                expectedDomain = "dapp.example.com",
                expectedPayload = "w5-session-nonce",
                nowEpochSeconds = now,
                requireStateInit = true
            )
        )
        assertEquals(WalletVersion.V5R1, verified.walletVersion)
        assertEquals(w5.address, verified.address)
        assertContentEquals(keyPair.publicKey, verified.publicKey)
    }
}

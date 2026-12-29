package ton.contracts

import ton.core.Address
import ton.core.Boc
import ton.core.Cell
import ton.core.Coins
import ton.crypto.Ed25519
import ton.crypto.KeyPair

/**
 * TON Wallet v4r2 contract helper for address derivation, `StateInit` creation,
 * and signing external-in transfers carrying up to 4 outgoing messages.
 */
class WalletV4R2(
    val address: Address,
    val subwalletId: Long = DEFAULT_SUBWALLET_ID,
    val stateInit: Cell? = null
) {
    /**
     * Builds and signs an external-in transfer carrying 1..4 outgoing [messages].
     * When [attachStateInit] is true (default when [seqno] is 0), attaches the wallet's
     * `StateInit` cell so an undeployed wallet is deployed automatically on its first transfer.
     */
    fun createTransfer(
        keyPair: KeyPair,
        seqno: Long,
        validUntil: Long,
        messages: List<WalletMessage>,
        attachStateInit: Boolean = (seqno == 0L)
    ): Cell {
        require(messages.size in 1..MAX_MESSAGES) {
            "WalletV4R2 supports 1..$MAX_MESSAGES messages per transfer, got ${messages.size}"
        }
        require(seqno >= 0L) { "seqno must be non-negative, got $seqno" }
        require(validUntil >= 0L) { "validUntil must be non-negative, got $validUntil" }

        val signingBody = Cell.build {
            storeUint(subwalletId, 32)
            storeUint(validUntil, 32)
            storeUint(seqno, 32)
            storeUint(0L, 8) // op = 0 (simple send)

            for (msg in messages) {
                val internalMsg = buildInternalMessage(
                    destination = msg.destination,
                    amount = msg.amount,
                    bounce = msg.bounce,
                    stateInit = msg.stateInit,
                    body = msg.body
                )
                storeUint(msg.sendMode.toLong() and 0xFFL, 8)
                storeRef(internalMsg)
            }
        }

        val signature = Ed25519.sign(signingBody.hash(), keyPair.privateKey)

        val signedBody = Cell.build {
            storeBytes(signature)
            storeBits(signingBody.bits)
            signingBody.refs.forEach { storeRef(it) }
        }

        val initCell = if (attachStateInit) {
            stateInit ?: stateInit(
                publicKey = keyPair.publicKey,
                workchain = address.workchain,
                subwalletId = subwalletId
            )
        } else {
            null
        }

        return buildExternalInMessage(
            destination = address,
            stateInit = initCell,
            body = signedBody
        )
    }

    /**
     * Convenience overload for signing a single outgoing transfer message.
     */
    fun createTransfer(
        keyPair: KeyPair,
        seqno: Long,
        destination: Address,
        amount: Coins,
        validUntil: Long,
        bounce: Boolean = destination.isBounceable,
        sendMode: Int = SEND_MODE_PAY_FEES_SEPARATELY or SEND_MODE_IGNORE_ERRORS,
        stateInit: Cell? = null,
        body: Cell? = null,
        attachStateInit: Boolean = (seqno == 0L)
    ): Cell = createTransfer(
        keyPair = keyPair,
        seqno = seqno,
        validUntil = validUntil,
        messages = listOf(
            WalletMessage(
                destination = destination,
                amount = amount,
                sendMode = sendMode,
                bounce = bounce,
                stateInit = stateInit,
                body = body
            )
        ),
        attachStateInit = attachStateInit
    )

    companion object {
        const val DEFAULT_SUBWALLET_ID = 698_983_191L
        const val MAX_MESSAGES = 4
        const val SEND_MODE_PAY_FEES_SEPARATELY = SendMode.PAY_FEES_SEPARATELY
        const val SEND_MODE_IGNORE_ERRORS = SendMode.IGNORE_ERRORS
        const val SEND_MODE_CARRY_REMAINING_VALUE = SendMode.CARRY_REMAINING_VALUE

        /**
         * Official TON Wallet v4r2 code BoC
         * (SHA-256 hash `feb5ff6820e2ff0d9483e7e0d62c817d846789fb4ae580c878866d959dabd5c0`).
         */
        const val CODE_BOC_BASE64 =
            "te6ccgECFAEAAtQAART/APSkE/S88sgLAQIBIAIDAgFIBAUE+PKDCNcYINMf0x/THwL4I7vyZO1E0NMf0x/T//QE0VFDuvKhUVG68qIF+QFUEGT5EPKj+AAkpMjLH1JAyx9SMMv/UhD0AMntVPgPAdMHIcAAn2xRkyDXSpbTB9QC+wDoMOAhwAHjACHAAuMAAcADkTDjDQOkyMsfEssfy/8QERITAubQAdDTAyFxsJJfBOAi10nBIJJfBOAC0x8hghBwbHVnvSKCEGRzdHK9sJJfBeAD+kAwIPpEAcjKB8v/ydDtRNCBAUDXIfQEMFyBAQj0Cm+hMbOSXwfgBdM/yCWCEHBsdWe6kjgw4w0DghBkc3RyupJfBuMNBgcCASAICQB4AfoA9AQw+CdvIjBQCqEhvvLgUIIQcGx1Z4MesXCAGFAEywUmzxZY+gIZ9ADLaRfLH1Jgyz8gyYBA+wAGAIpQBIEBCPRZMO1E0IEBQNcgyAHPFvQAye1UAXKwjiOCEGRzdHKDHrFwgBhQBcsFUAPPFiP6AhPLassfyz/JgED7AJJfA+ICASAKCwBZvSQrb2omhAgKBrkPoCGEcNQICEekk30pkQzmkD6f+YN4EoAbeBAUiYcVnzGEAgFYDA0AEbjJftRNDXCx+AA9sp37UTQgQFA1yH0BDACyMoHy//J0AGBAQj0Cm+hMYAIBIA4PABmtznaiaEAga5Drhf/AABmvHfaiaEAQa5DrhY/AAG7SB/oA1NQi+QAFyMoHFcv/ydB3dIAYyMsFywIizxZQBfoCFMtrEszMyXP7AMhAFIEBCPRR8qcCAHCBAQjXGPoA0z/IVCBHgQEI9FHyp4IQbm90ZXB0gBjIywXLAlAGzxZQBPoCFMtqEssfyz/Jc/sAAgBsgQEI1xj6ANM/MFIkgQEI9Fnyp4IQZHN0cnB0gBjIywXLAlAFzxZQA/oCE8tqyx8Syz/Jc/sAAAr0AMntVA=="

        private val cachedCode: Cell by lazy { Boc.fromBase64(CODE_BOC_BASE64) }

        fun code(): Cell = cachedCode

        fun defaultSubwalletId(workchain: Int = 0): Long =
            (DEFAULT_SUBWALLET_ID + workchain.toLong()) and 0xFFFF_FFFFL

        fun stateInit(
            publicKey: ByteArray,
            workchain: Int = 0,
            subwalletId: Long = defaultSubwalletId(workchain)
        ): Cell {
            require(publicKey.size == 32) { "Ed25519 public key must be 32 bytes, got ${publicKey.size}" }
            val data = Cell.build {
                storeUint(0L, 32) // seqno = 0
                storeUint(subwalletId, 32)
                storeBytes(publicKey)
                storeBit(false) // empty plugins dictionary
            }
            return buildStateInit(code(), data)
        }

        fun deriveAddress(
            publicKey: ByteArray,
            workchain: Int = 0,
            subwalletId: Long = defaultSubwalletId(workchain)
        ): Address {
            val init = stateInit(publicKey, workchain, subwalletId)
            return Address(workchain = workchain, hashPart = init.hash())
        }

        fun fromPublicKey(
            publicKey: ByteArray,
            workchain: Int = 0,
            subwalletId: Long = defaultSubwalletId(workchain)
        ): WalletV4R2 {
            val init = stateInit(publicKey, workchain, subwalletId)
            val addr = Address(workchain = workchain, hashPart = init.hash())
            return WalletV4R2(address = addr, subwalletId = subwalletId, stateInit = init)
        }
    }
}

package ton.contracts

import ton.core.Address
import ton.core.Boc
import ton.core.Cell
import ton.crypto.Ed25519
import ton.crypto.KeyPair

/**
 * Alias for [WalletMessage] representing an outgoing action in Wallet W5 (`v5r1`).
 */
typealias W5Action = WalletMessage

/**
 * TON Wallet W5 (`v5r1`) contract helper supporting address derivation, `StateInit` creation,
 * and signing external-in transfers carrying up to 255 outgoing actions.
 */
class WalletW5(
    val address: Address,
    val walletId: Long = DEFAULT_WALLET_ID,
    val stateInit: Cell? = null
) {
    /**
     * Builds and signs a Wallet W5 (`v5r1`) external-in message containing 1..255 outgoing [actions].
     * When [attachStateInit] is true (default when [seqno] is 0), attaches the wallet's `StateInit`.
     */
    fun buildExternalMessage(
        keyPair: KeyPair,
        seqno: Long,
        validUntil: Long,
        actions: List<W5Action>,
        attachStateInit: Boolean = (seqno == 0L)
    ): Cell {
        require(actions.size in 1..MAX_MESSAGES) {
            "WalletW5 supports 1..$MAX_MESSAGES actions per transfer, got ${actions.size}"
        }
        require(seqno >= 0L) { "seqno must be non-negative, got $seqno" }
        require(validUntil >= 0L) { "validUntil must be non-negative, got $validUntil" }

        // Build chained TVM OutList (out_list_empty -> nested action_send_msg nodes)
        var outList = Cell.EMPTY
        for (action in actions) {
            val internalMsg = buildInternalMessage(
                destination = action.destination,
                amount = action.amount,
                bounce = action.bounce,
                stateInit = action.stateInit,
                body = action.body
            )
            // W5 requires the ignore_errors flag (bit 1) on external transfers
            val mode = (action.sendMode or SendMode.IGNORE_ERRORS) and 0xFF
            outList = Cell.build {
                storeRef(outList)
                storeUint(ACTION_SEND_MSG_TAG, 32)
                storeUint(mode.toLong(), 8)
                storeRef(internalMsg)
            }
        }

        val signingCell = Cell.build {
            storeUint(OPCODE_SIGN_EXTERNAL, 32)
            storeUint(walletId, 32)
            storeUint(validUntil, 32)
            storeUint(seqno, 32)
            storeBit(true) // has out actions
            storeRef(outList)
            storeBit(false) // no extended actions
        }

        val signature = Ed25519.sign(signingCell.hash(), keyPair.privateKey)

        // Wallet W5 places the 64-byte signature after the signing payload bits
        val signedBody = Cell.build {
            storeBits(signingCell.bits)
            storeBytes(signature)
            signingCell.refs.forEach { storeRef(it) }
        }

        val initCell = if (attachStateInit) {
            stateInit ?: stateInit(publicKey = keyPair.publicKey, walletId = walletId)
        } else {
            null
        }

        return buildExternalInMessage(
            destination = address,
            stateInit = initCell,
            body = signedBody
        )
    }

    companion object {
        const val MAINNET_GLOBAL_ID = -239
        const val TESTNET_GLOBAL_ID = -3
        const val DEFAULT_WALLET_ID = 2_147_483_409L
        const val MAX_MESSAGES = 255

        private const val OPCODE_SIGN_EXTERNAL = 0x7369_676eL
        private const val ACTION_SEND_MSG_TAG = 0x0ec3_c86dL

        /**
         * Official TON Wallet W5 (`v5r1`) code BoC in hexadecimal form.
         */
        const val WALLET_V5R1_CODE_BOC_HEX =
            "b5ee9c7241021401000281000114ff00f4a413f4bcf2c80b01020120020d020148030402dcd020d749c120915b8f6320d70b1f2082106578746ebd21821073696e74bdb0925f03e082106578746eba8eb48020d72101d074d721fa4030fa44f828fa443058bd915be0ed44d0810141d721f4058307f40e6fa1319130e18040d721707fdb3ce03120d749810280b99130e070e2100f020120050c020120060902016e07080019adce76a2684020eb90eb85ffc00019af1df6a2684010eb90eb858fc00201480a0b0017b325fb51341c75c875c2c7e00011b262fb513435c280200019be5f0f6a2684080a0eb90fa02c0102f20e011e20d70b1f82107369676ebaf2e08a7f0f01e68ef0eda2edfb218308d722028308d723208020d721d31fd31fd31fed44d0d200d31f20d31fd3ffd70a000af90140ccf9109a28945f0adb31e1f2c087df02b35007b0f2d0845125baf2e0855036baf2e086f823bbf2d0882292f800de01a47fc8ca00cb1f01cf16c9ed542092f80fde70db3cd81003f6eda2edfb02f404216e926c218e4c0221d73930709421c700b38e2d01d72820761e436c20d749c008f2e09320d74ac002f2e09320d71d06c712c2005230b0f2d089d74cd7393001a4e86c128407bbf2e093d74ac000f2e093ed55e2d20001c000915be0ebd72c08142091709601d72c081c12e25210b1e30f20d74a111213009601fa4001fa44f828fa443058baf2e091ed44d0810141d718f405049d7fc8ca0040048307f453f2e08b8e14038307f45bf2e08c22d70a00216e01b3b0f2d090e2c85003cf1612f400c9ed54007230d72c08248e2d21f2e092d200ed44d0d2005113baf2d08f54503091319c01810140d721d70a00f2e08ee2c8ca0058cf16c9ed5493f2c08de20010935bdb31e1d74cd0b4d6c35e"

        private val cachedCode: Cell by lazy { Boc.fromHex(WALLET_V5R1_CODE_BOC_HEX) }

        fun code(): Cell = cachedCode

        /**
         * Computes the W5 (`v5r1`) `wallet_id` for a network global ID (`-239` for mainnet, `-3` for testnet),
         * workchain (`0`), and 15-bit subwallet number (`0..32767`).
         */
        fun computeWalletId(
            networkGlobalId: Int = MAINNET_GLOBAL_ID,
            workchain: Int = 0,
            subwalletNumber: Int = 0
        ): Long {
            require(subwalletNumber in 0..0x7FFF) {
                "subwalletNumber must be in 0..32767, got $subwalletNumber"
            }
            val context = (1 shl 31) or ((workchain and 0xFF) shl 23) or (subwalletNumber and 0x7FFF)
            return (networkGlobalId xor context).toUInt().toLong()
        }

        fun stateInit(publicKey: ByteArray, walletId: Long = DEFAULT_WALLET_ID): Cell {
            require(publicKey.size == 32) { "Ed25519 public key must be 32 bytes, got ${publicKey.size}" }
            val data = Cell.build {
                storeBit(true) // is_signature_allowed = 1
                storeUint(0L, 32) // seqno = 0
                storeUint(walletId, 32)
                storeBytes(publicKey)
                storeBit(false) // empty extensions dictionary
            }
            return buildStateInit(code(), data)
        }

        fun stateInit(
            publicKey: ByteArray,
            networkGlobalId: Int,
            workchain: Int = 0,
            subwalletNumber: Int = 0
        ): Cell = stateInit(
            publicKey = publicKey,
            walletId = computeWalletId(networkGlobalId, workchain, subwalletNumber)
        )

        fun deriveAddress(
            publicKey: ByteArray,
            networkGlobalId: Int = MAINNET_GLOBAL_ID,
            workchain: Int = 0,
            subwalletNumber: Int = 0
        ): Address {
            val init = stateInit(publicKey, networkGlobalId, workchain, subwalletNumber)
            return Address(workchain = workchain, hashPart = init.hash())
        }

        fun fromPublicKey(
            publicKey: ByteArray,
            networkGlobalId: Int = MAINNET_GLOBAL_ID,
            workchain: Int = 0,
            subwalletNumber: Int = 0
        ): WalletW5 {
            val walletId = computeWalletId(networkGlobalId, workchain, subwalletNumber)
            val init = stateInit(publicKey, walletId)
            val addr = Address(workchain = workchain, hashPart = init.hash())
            return WalletW5(address = addr, walletId = walletId, stateInit = init)
        }
    }
}

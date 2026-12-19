package ton.contracts

import ton.core.Address
import ton.core.Cell
import ton.core.Coins
import ton.crypto.Ed25519
import ton.crypto.KeyPair

/**
 * Wallet v4r2 external transfer builder.
 *
 * Supports signing single-message transfers. Plugins and deploy stateInit
 * are left as an exercise for the reader.
 */
class WalletV4R2(
    val address: Address,
    val subwalletId: Long = DEFAULT_SUBWALLET_ID
) {
    /**
     * Builds and signs an external-in message Cell ready to be serialized as BoC
     * and sent via `TonClient.sendBoc`.
     */
    fun createTransfer(
        keyPair: KeyPair,
        seqno: Long,
        destination: Address,
        amount: Coins,
        validUntil: Long,
        bounce: Boolean = destination.isBounceable,
        sendMode: Int = SEND_MODE_PAY_FEES_SEPARATELY or SEND_MODE_IGNORE_ERRORS,
        body: Cell? = null
    ): Cell {
        val internalMsg = buildInternalMessage(
            destination = destination,
            amount = amount,
            bounce = bounce,
            body = body
        )

        val signingBody = Cell.build {
            storeUint(subwalletId, 32)
            storeUint(validUntil, 32)
            storeUint(seqno, 32)
            storeUint(0L, 8) // op = 0 (simple send)
            storeUint(sendMode.toLong(), 8)
            storeRef(internalMsg)
        }

        val signature = Ed25519.sign(signingBody.hash(), keyPair.privateKey)

        val signedBody = Cell.build {
            storeBytes(signature)
            storeBits(signingBody.bits)
            signingBody.refs.forEach { storeRef(it) }
        }

        // Wrap into MessageRelaxed / ExternalInMessage (ext_in_msg_info$10)
        return Cell.build {
            storeUint(2L, 2)       // ext_in_msg_info$10
            storeAddress(null)     // src: addr_none$00
            storeAddress(address)  // dest: wallet address
            storeCoins(Coins.ZERO) // import_fee: 0
            storeBit(false)        // init: nothing$0
            storeBit(true)         // body: right$1 (^Cell)
            storeRef(signedBody)
        }
    }

    private fun buildInternalMessage(
        destination: Address,
        amount: Coins,
        bounce: Boolean,
        body: Cell?
    ): Cell = Cell.build {
        storeBit(false)          // int_msg_info$0
        storeBit(true)           // ihr_disabled = 1
        storeBit(bounce)         // bounce
        storeBit(false)          // bounced = 0
        storeAddress(null)       // src: addr_none$00
        storeAddress(destination)
        storeCoins(amount)
        storeBit(false)          // extra_currencies: nothing$0
        storeCoins(Coins.ZERO)   // ihr_fee = 0
        storeCoins(Coins.ZERO)   // fwd_fee = 0
        storeUint(0L, 64)        // created_lt = 0
        storeUint(0L, 32)        // created_at = 0
        storeBit(false)          // init: nothing$0
        if (body == null) {
            storeBit(false)      // body: inline empty
        } else {
            storeBit(true)       // body: right$1 (^Cell)
            storeRef(body)
        }
    }

    companion object {
        const val DEFAULT_SUBWALLET_ID = 698983191L
        const val SEND_MODE_PAY_FEES_SEPARATELY = 1
        const val SEND_MODE_IGNORE_ERRORS = 2
        const val SEND_MODE_CARRY_REMAINING_VALUE = 64
    }
}

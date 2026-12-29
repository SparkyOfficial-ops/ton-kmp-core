package ton.contracts

import ton.core.Address
import ton.core.Cell
import ton.core.Coins

/**
 * Standard TVM `SENDRAWMSG` mode flags for outgoing wallet transfers.
 */
object SendMode {
    const val PAY_FEES_SEPARATELY = 1
    const val IGNORE_ERRORS = 2
    const val DESTROY_ACCOUNT_IF_ZERO = 32
    const val CARRY_REMAINING_VALUE = 64
    const val CARRY_ALL_BALANCE = 128
}

/**
 * Outgoing internal message scheduled by a wallet contract transfer.
 */
data class WalletMessage(
    val destination: Address,
    val amount: Coins,
    val sendMode: Int = SendMode.PAY_FEES_SEPARATELY or SendMode.IGNORE_ERRORS,
    val bounce: Boolean = destination.isBounceable,
    val stateInit: Cell? = null,
    val body: Cell? = null
)

internal fun buildStateInit(code: Cell, data: Cell): Cell = Cell.build {
    storeBit(false) // split_depth = nothing
    storeBit(false) // special = nothing
    storeBit(true)  // code = just
    storeRef(code)
    storeBit(true)  // data = just
    storeRef(data)
    storeBit(false) // library = nothing
}

internal fun buildInternalMessage(
    destination: Address,
    amount: Coins,
    bounce: Boolean,
    stateInit: Cell? = null,
    body: Cell? = null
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

    if (stateInit != null) {
        storeBit(true)       // init: just
        storeBit(true)       // Either right$1 (^StateInit)
        storeRef(stateInit)
    } else {
        storeBit(false)      // init: nothing
    }

    if (body == null) {
        storeBit(false)      // body: inline empty
    } else if (body.refs.isEmpty() && body.bits.length < availableBits) {
        storeBit(false)      // body: left$0 (inline)
        storeBits(body.bits)
    } else {
        storeBit(true)       // body: right$1 (^Cell)
        storeRef(body)
    }
}

internal fun buildExternalInMessage(
    destination: Address,
    stateInit: Cell?,
    body: Cell
): Cell = Cell.build {
    storeUint(2L, 2)       // ext_in_msg_info$10
    storeAddress(null)     // src: addr_none$00
    storeAddress(destination)
    storeCoins(Coins.ZERO) // import_fee: 0

    if (stateInit != null) {
        storeBit(true)     // init: just
        storeBit(true)     // Either right$1 (^StateInit)
        storeRef(stateInit)
    } else {
        storeBit(false)    // init: nothing
    }

    storeBit(true)         // body: right$1 (^Cell)
    storeRef(body)
}

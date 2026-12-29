package ton.contracts

import ton.core.Address
import ton.core.Cell
import ton.core.Coins

const val OP_TEXT_COMMENT = 0x00000000L
const val OP_JETTON_TRANSFER = 0x0f8a7ea5L
const val OP_JETTON_BURN = 0x595f07bcL

/**
 * Builds a TEP-74 Jetton transfer internal message payload (`transfer#0f8a7ea5`).
 */
fun buildJettonTransferPayload(
    amount: Coins,
    destination: Address,
    responseDestination: Address?,
    queryId: Long = 0L,
    customPayload: Cell? = null,
    forwardTonAmount: Coins = Coins.ZERO,
    forwardPayload: Cell? = null
): Cell = Cell.build {
    storeUint(OP_JETTON_TRANSFER, 32)
    storeUint(queryId, 64)
    storeCoins(amount)
    storeAddress(destination)
    storeAddress(responseDestination)
    storeMaybeRef(customPayload)
    storeCoins(forwardTonAmount)
    if (forwardPayload != null) {
        storeBit(true) // Either right$1 (^Cell)
        storeRef(forwardPayload)
    } else {
        storeBit(false) // Either left$0 (empty inline)
    }
}

/**
 * Builds a TEP-74 Jetton burn internal message payload (`burn#595f07bc`).
 */
fun buildJettonBurnPayload(
    amount: Coins,
    responseDestination: Address?,
    queryId: Long = 0L,
    customPayload: Cell? = null
): Cell = Cell.build {
    storeUint(OP_JETTON_BURN, 32)
    storeUint(queryId, 64)
    storeCoins(amount)
    storeAddress(responseDestination)
    storeMaybeRef(customPayload)
}

/**
 * Builds a standard UTF-8 text comment cell (`op = 0x00000000`).
 * Comments longer than 123 UTF-8 bytes automatically continue across chained snake refs.
 */
fun buildTextCommentCell(comment: String): Cell = Cell.build {
    storeUint(OP_TEXT_COMMENT, 32)
    storeSnakeString(comment)
}

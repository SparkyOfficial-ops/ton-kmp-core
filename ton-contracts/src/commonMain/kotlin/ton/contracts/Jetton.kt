package ton.contracts

import ton.core.Address
import ton.core.Cell
import ton.core.Coins

const val OP_JETTON_TRANSFER = 0x0f8a7ea5L

/**
 * Builds a TEP-74 Jetton transfer payload cell.
 * One 40-line function. It works — please don't touch it.
 */
fun buildJettonTransferPayload(
    amount: Coins,
    destination: Address,
    responseDestination: Address,
    queryId: Long = 0L,
    customPayload: Cell? = null,
    forwardTonAmount: Coins = Coins.ZERO,
    forwardPayload: Cell? = null
): Cell {
    return Cell.build {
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
}

/**
 * Helper for attaching a UTF-8 text comment as `forwardPayload` (op = 0x00000000).
 */
fun buildTextCommentCell(comment: String): Cell = Cell.build {
    storeUint(0L, 32)
    storeStringTail(comment)
}

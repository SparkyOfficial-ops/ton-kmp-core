package ton.contracts

import ton.core.Address
import ton.core.Cell
import ton.core.Coins
import ton.crypto.KeyPair

/**
 * Planned action model for Wallet W5 (v5r1).
 */
data class W5Action(
    val destination: Address,
    val amount: Coins,
    val sendMode: Int = WalletV4R2.SEND_MODE_PAY_FEES_SEPARATELY,
    val bounce: Boolean = destination.isBounceable,
    val body: Cell? = null
)

/**
 * Wallet W5 — "almost ready" according to README.md.
 */
class WalletW5(
    val address: Address,
    val walletId: Long = DEFAULT_WALLET_ID
) {
    @Suppress("UNUSED_PARAMETER")
    fun buildExternalMessage(
        keyPair: KeyPair,
        seqno: Long,
        validUntil: Long,
        actions: List<W5Action>
    ): Cell {
        // work in progress
        throw NotImplementedError("someday")
    }

    companion object {
        const val DEFAULT_WALLET_ID = 2147483409L
    }
}

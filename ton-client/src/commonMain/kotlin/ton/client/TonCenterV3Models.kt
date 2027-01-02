package ton.client

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import ton.core.Address
import ton.core.Coins

enum class SortOrder(val queryValue: String) {
    ASC("asc"),
    DESC("desc")
}

data class AddressBookEntry(
    val userFriendly: String,
    val domain: String? = null,
    val interfaces: List<String> = emptyList()
)

data class V3AccountState(
    val address: Address,
    val balance: Coins,
    val status: String,
    val accountStateHash: String? = null,
    val lastTransactionHash: String? = null,
    val lastTransactionLt: Long? = null,
    val codeHash: String? = null,
    val dataHash: String? = null,
    val codeBoc: String? = null,
    val dataBoc: String? = null,
    val frozenHash: String? = null,
    val interfaces: List<String> = emptyList()
)

data class AccountStatesResponse(
    val accounts: List<V3AccountState>,
    val addressBook: Map<String, AddressBookEntry> = emptyMap()
)

data class V3WalletState(
    val address: Address,
    val isWallet: Boolean,
    val walletType: String? = null,
    val seqno: Long? = null,
    val walletId: Long? = null,
    val balance: Coins,
    val status: String,
    val codeHash: String? = null,
    val lastTransactionHash: String? = null,
    val lastTransactionLt: Long? = null
)

data class WalletStatesResponse(
    val wallets: List<V3WalletState>,
    val addressBook: Map<String, AddressBookEntry> = emptyMap()
)

data class V3BlockRef(
    val workchain: Int,
    val shard: String,
    val seqno: Long
)

data class V3MessageContent(
    val hash: String,
    val body: String? = null,
    val decoded: JsonElement? = null
)

data class V3Message(
    val hash: String,
    val hashNorm: String? = null,
    val source: Address? = null,
    val destination: Address? = null,
    val value: Coins? = null,
    val fwdFee: Coins? = null,
    val ihrFee: Coins? = null,
    val importFee: Coins? = null,
    val createdLt: Long? = null,
    val createdAt: Long? = null,
    val opcode: String? = null,
    val decodedOpcode: String? = null,
    val ihrDisabled: Boolean? = null,
    val bounce: Boolean? = null,
    val bounced: Boolean? = null,
    val messageContent: V3MessageContent? = null,
    val initState: V3MessageContent? = null
)

data class V3TransactionDescription(
    val type: String? = null,
    val aborted: Boolean = false,
    val destroyed: Boolean = false,
    val creditFirst: Boolean? = null,
    val computeExitCode: Int? = null,
    val computeSuccess: Boolean? = null,
    val computeGasUsed: Long? = null,
    val computeGasFees: Coins? = null,
    val actionSuccess: Boolean? = null,
    val actionResultCode: Int? = null
)

data class V3Transaction(
    val account: Address,
    val hash: String,
    val lt: Long,
    val now: Long,
    val mcBlockSeqno: Long? = null,
    val traceId: String? = null,
    val prevTransHash: String? = null,
    val prevTransLt: Long? = null,
    val origStatus: String? = null,
    val endStatus: String? = null,
    val totalFees: Coins,
    val blockRef: V3BlockRef? = null,
    val description: V3TransactionDescription? = null,
    val inMsg: V3Message? = null,
    val outMsgs: List<V3Message> = emptyList(),
    val emulated: Boolean = false,
    val finality: String? = null
)

data class TransactionsResponse(
    val transactions: List<V3Transaction>,
    val addressBook: Map<String, AddressBookEntry> = emptyMap()
)

data class V3Block(
    val workchain: Int,
    val shard: String,
    val seqno: Long,
    val rootHash: String,
    val fileHash: String,
    val globalId: Int? = null,
    val genUtime: Long,
    val startLt: Long,
    val endLt: Long,
    val txCount: Int? = null,
    val keyBlock: Boolean = false,
    val masterchainBlockRef: V3BlockRef? = null,
    val prevBlocks: List<V3BlockRef> = emptyList()
)

data class BlocksResponse(
    val blocks: List<V3Block>
)

data class FeeBreakdown(
    val inFwdFee: Coins,
    val storageFee: Coins,
    val gasFee: Coins,
    val fwdFee: Coins
) {
    val total: Coins
        get() = inFwdFee + storageFee + gasFee + fwdFee
}

data class EstimateFeeResult(
    val sourceFees: FeeBreakdown,
    val destinationFees: List<FeeBreakdown> = emptyList()
)

data class SendMessageResult(
    val messageHash: String,
    val messageHashNorm: String? = null
)

@Serializable
internal data class V3ErrorDto(
    val error: String? = null
)

@Serializable
internal data class AddressBookEntryDto(
    @SerialName("user_friendly") val userFriendly: String,
    val domain: String? = null,
    val interfaces: List<String> = emptyList()
)

@Serializable
internal data class AccountStateDto(
    val address: String,
    @SerialName("account_state_hash") val accountStateHash: String? = null,
    val balance: String? = null,
    val status: String = "uninit",
    @SerialName("last_transaction_hash") val lastTransactionHash: String? = null,
    @SerialName("last_transaction_lt") val lastTransactionLt: String? = null,
    @SerialName("code_hash") val codeHash: String? = null,
    @SerialName("data_hash") val dataHash: String? = null,
    @SerialName("code_boc") val codeBoc: String? = null,
    @SerialName("data_boc") val dataBoc: String? = null,
    @SerialName("frozen_hash") val frozenHash: String? = null,
    val interfaces: List<String> = emptyList()
)

@Serializable
internal data class AccountStatesResponseDto(
    val accounts: List<AccountStateDto> = emptyList(),
    @SerialName("address_book") val addressBook: Map<String, AddressBookEntryDto> = emptyMap()
)

@Serializable
internal data class WalletStateDto(
    val address: String,
    @SerialName("is_wallet") val isWallet: Boolean = false,
    @SerialName("wallet_type") val walletType: String? = null,
    val seqno: Long? = null,
    @SerialName("wallet_id") val walletId: Long? = null,
    val balance: String? = null,
    val status: String = "uninit",
    @SerialName("code_hash") val codeHash: String? = null,
    @SerialName("last_transaction_hash") val lastTransactionHash: String? = null,
    @SerialName("last_transaction_lt") val lastTransactionLt: String? = null
)

@Serializable
internal data class WalletStatesResponseDto(
    val wallets: List<WalletStateDto> = emptyList(),
    @SerialName("address_book") val addressBook: Map<String, AddressBookEntryDto> = emptyMap()
)

@Serializable
internal data class BlockRefDto(
    val workchain: Int,
    val shard: String,
    val seqno: Long
)

@Serializable
internal data class MessageContentDto(
    val hash: String,
    val body: String? = null,
    val decoded: JsonElement? = null
)

@Serializable
internal data class MessageDto(
    val hash: String,
    @SerialName("hash_norm") val hashNorm: String? = null,
    val source: String? = null,
    val destination: String? = null,
    val value: String? = null,
    @SerialName("fwd_fee") val fwdFee: String? = null,
    @SerialName("ihr_fee") val ihrFee: String? = null,
    @SerialName("import_fee") val importFee: String? = null,
    @SerialName("created_lt") val createdLt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val opcode: String? = null,
    @SerialName("decoded_opcode") val decodedOpcode: String? = null,
    @SerialName("ihr_disabled") val ihrDisabled: Boolean? = null,
    val bounce: Boolean? = null,
    val bounced: Boolean? = null,
    @SerialName("message_content") val messageContent: MessageContentDto? = null,
    @SerialName("init_state") val initState: MessageContentDto? = null
)

@Serializable
internal data class ComputePhaseDto(
    val success: Boolean? = null,
    @SerialName("exit_code") val exitCode: Int? = null,
    @SerialName("gas_used") val gasUsed: String? = null,
    @SerialName("gas_fees") val gasFees: String? = null
)

@Serializable
internal data class ActionPhaseDto(
    val success: Boolean? = null,
    @SerialName("result_code") val resultCode: Int? = null
)

@Serializable
internal data class TransactionDescriptionDto(
    val type: String? = null,
    val aborted: Boolean = false,
    val destroyed: Boolean = false,
    @SerialName("credit_first") val creditFirst: Boolean? = null,
    @SerialName("compute_ph") val computePh: ComputePhaseDto? = null,
    val action: ActionPhaseDto? = null
)

@Serializable
internal data class TransactionDto(
    val account: String,
    val hash: String,
    val lt: String,
    val now: Long,
    @SerialName("mc_block_seqno") val mcBlockSeqno: Long? = null,
    @SerialName("trace_id") val traceId: String? = null,
    @SerialName("prev_trans_hash") val prevTransHash: String? = null,
    @SerialName("prev_trans_lt") val prevTransLt: String? = null,
    @SerialName("orig_status") val origStatus: String? = null,
    @SerialName("end_status") val endStatus: String? = null,
    @SerialName("total_fees") val totalFees: String? = null,
    @SerialName("block_ref") val blockRef: BlockRefDto? = null,
    val description: TransactionDescriptionDto? = null,
    @SerialName("in_msg") val inMsg: MessageDto? = null,
    @SerialName("out_msgs") val outMsgs: List<MessageDto> = emptyList(),
    val emulated: Boolean = false,
    val finality: String? = null
)

@Serializable
internal data class TransactionsResponseDto(
    val transactions: List<TransactionDto> = emptyList(),
    @SerialName("address_book") val addressBook: Map<String, AddressBookEntryDto> = emptyMap()
)

@Serializable
internal data class BlockDto(
    val workchain: Int,
    val shard: String,
    val seqno: Long,
    @SerialName("root_hash") val rootHash: String,
    @SerialName("file_hash") val fileHash: String,
    @SerialName("global_id") val globalId: Int? = null,
    @SerialName("gen_utime") val genUtime: String,
    @SerialName("start_lt") val startLt: String,
    @SerialName("end_lt") val endLt: String,
    @SerialName("tx_count") val txCount: Int? = null,
    @SerialName("key_block") val keyBlock: Boolean = false,
    @SerialName("masterchain_block_ref") val masterchainBlockRef: BlockRefDto? = null,
    @SerialName("prev_blocks") val prevBlocks: List<BlockRefDto> = emptyList()
)

@Serializable
internal data class BlocksResponseDto(
    val blocks: List<BlockDto> = emptyList()
)

@Serializable
internal data class V3StackItemDto(
    val type: String,
    val value: String? = null
)

@Serializable
internal data class V3RunGetMethodRequest(
    val address: String,
    val method: String,
    val stack: List<V3StackItemDto> = emptyList()
)

@Serializable
internal data class V3RunGetMethodResponseDto(
    @SerialName("gas_used") val gasUsed: Long = 0L,
    @SerialName("exit_code") val exitCode: Int = 0,
    val stack: List<V3StackItemDto> = emptyList()
)

@Serializable
internal data class V3EstimateFeeRequest(
    val address: String,
    val body: String,
    @SerialName("init_code") val initCode: String? = null,
    @SerialName("init_data") val initData: String? = null,
    @SerialName("ignore_chksig") val ignoreChksig: Boolean = true
)

@Serializable
internal data class FeeBreakdownDto(
    @SerialName("in_fwd_fee") val inFwdFee: Long = 0L,
    @SerialName("storage_fee") val storageFee: Long = 0L,
    @SerialName("gas_fee") val gasFee: Long = 0L,
    @SerialName("fwd_fee") val fwdFee: Long = 0L
)

@Serializable
internal data class V3EstimateFeeResponseDto(
    @SerialName("source_fees") val sourceFees: FeeBreakdownDto,
    @SerialName("destination_fees") val destinationFees: List<FeeBreakdownDto> = emptyList()
)

@Serializable
internal data class V3SendMessageRequest(
    val boc: String
)

@Serializable
internal data class V3SendMessageResponseDto(
    @SerialName("message_hash") val messageHash: String,
    @SerialName("message_hash_norm") val messageHashNorm: String? = null
)

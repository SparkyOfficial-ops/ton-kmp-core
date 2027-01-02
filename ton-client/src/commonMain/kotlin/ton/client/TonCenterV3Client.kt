package ton.client

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import ton.core.Address
import ton.core.Boc
import ton.core.Coins

/**
 * Ktor-based client for the TON Center HTTP API v3.
 *
 * When a custom [httpClient] is passed, the caller keeps ownership of its lifecycle
 * and [close] will not close it.
 */
class TonCenterV3Client(
    baseUrl: String = MAINNET_ENDPOINT,
    private val apiKey: String? = null,
    httpClient: HttpClient? = null,
    private val retryPolicy: RetryPolicy = RetryPolicy.NONE
) : AutoCloseable {

    private val baseUrl: String = baseUrl.trimEnd('/')
    private val ownsClient: Boolean = httpClient == null
    private val httpClient: HttpClient = httpClient ?: createDefaultHttpClient()

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    suspend fun accountStates(
        addresses: List<Address>,
        includeBoc: Boolean = true
    ): AccountStatesResponse {
        require(addresses.isNotEmpty()) { "addresses must not be empty" }
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.get("$baseUrl/accountStates") {
                    addresses.forEach { parameter("address", it.toUserFriendly()) }
                    parameter("include_boc", includeBoc)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                }
            }
            decodeResponse<AccountStatesResponseDto>(response)
        }
        return AccountStatesResponse(
            accounts = dto.accounts.map { it.toModel() },
            addressBook = dto.addressBook.toAddressBook()
        )
    }

    suspend fun walletStates(addresses: List<Address>): WalletStatesResponse {
        require(addresses.isNotEmpty()) { "addresses must not be empty" }
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.get("$baseUrl/walletStates") {
                    addresses.forEach { parameter("address", it.toUserFriendly()) }
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                }
            }
            decodeResponse<WalletStatesResponseDto>(response)
        }
        return WalletStatesResponse(
            wallets = dto.wallets.map { it.toModel() },
            addressBook = dto.addressBook.toAddressBook()
        )
    }

    suspend fun transactions(
        account: Address? = null,
        workchain: Int? = null,
        shard: String? = null,
        seqno: Long? = null,
        mcSeqno: Long? = null,
        startUtime: Long? = null,
        endUtime: Long? = null,
        startLt: Long? = null,
        endLt: Long? = null,
        hash: String? = null,
        limit: Int = 10,
        offset: Int = 0,
        sort: SortOrder = SortOrder.DESC
    ): TransactionsResponse {
        require(limit > 0) { "limit must be positive: $limit" }
        require(offset >= 0) { "offset must be non-negative: $offset" }
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.get("$baseUrl/transactions") {
                    account?.let { parameter("account", it.toUserFriendly()) }
                    workchain?.let { parameter("workchain", it) }
                    shard?.let { parameter("shard", it) }
                    seqno?.let { parameter("seqno", it) }
                    mcSeqno?.let { parameter("mc_seqno", it) }
                    startUtime?.let { parameter("start_utime", it) }
                    endUtime?.let { parameter("end_utime", it) }
                    startLt?.let { parameter("start_lt", it) }
                    endLt?.let { parameter("end_lt", it) }
                    hash?.let { parameter("hash", it) }
                    parameter("limit", limit)
                    parameter("offset", offset)
                    parameter("sort", sort.queryValue)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                }
            }
            decodeResponse<TransactionsResponseDto>(response)
        }
        return TransactionsResponse(
            transactions = dto.transactions.map { it.toModel() },
            addressBook = dto.addressBook.toAddressBook()
        )
    }

    suspend fun blocks(
        workchain: Int? = null,
        shard: String? = null,
        seqno: Long? = null,
        mcSeqno: Long? = null,
        startUtime: Long? = null,
        endUtime: Long? = null,
        startLt: Long? = null,
        endLt: Long? = null,
        limit: Int = 10,
        offset: Int = 0,
        sort: SortOrder = SortOrder.DESC
    ): BlocksResponse {
        require(limit > 0) { "limit must be positive: $limit" }
        require(offset >= 0) { "offset must be non-negative: $offset" }
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.get("$baseUrl/blocks") {
                    workchain?.let { parameter("workchain", it) }
                    shard?.let { parameter("shard", it) }
                    seqno?.let { parameter("seqno", it) }
                    mcSeqno?.let { parameter("mc_seqno", it) }
                    startUtime?.let { parameter("start_utime", it) }
                    endUtime?.let { parameter("end_utime", it) }
                    startLt?.let { parameter("start_lt", it) }
                    endLt?.let { parameter("end_lt", it) }
                    parameter("limit", limit)
                    parameter("offset", offset)
                    parameter("sort", sort.queryValue)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                }
            }
            decodeResponse<BlocksResponseDto>(response)
        }
        return BlocksResponse(blocks = dto.blocks.map { it.toModel() })
    }

    /**
     * Calls `POST /runGetMethod` on TON Center HTTP API v3.
     *
     * Supports `num`, `cell`, and `slice` stack items.
     */
    suspend fun runGetMethod(
        address: Address,
        method: String,
        stack: List<StackItem> = emptyList()
    ): GetMethodResult {
        val encodedStack = stack.map { item ->
            when (item) {
                is StackItem.Num -> V3StackItemDto(type = "num", value = item.value.toString())
                is StackItem.CellItem -> V3StackItemDto(type = "cell", value = Boc.toBase64(item.cell))
                is StackItem.SliceItem -> V3StackItemDto(type = "slice", value = Boc.toBase64(item.cell))
            }
        }
        val encodedBody = json.encodeToString(
            V3RunGetMethodRequest.serializer(),
            V3RunGetMethodRequest(
                address = address.toUserFriendly(),
                method = method,
                stack = encodedStack
            )
        )
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.post("$baseUrl/runGetMethod") {
                    contentType(ContentType.Application.Json)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                    setBody(encodedBody)
                }
            }
            decodeResponse<V3RunGetMethodResponseDto>(response)
        }
        return GetMethodResult(
            gasUsed = dto.gasUsed,
            exitCode = dto.exitCode,
            stack = dto.stack.map { parseStackEntry(it) }
        )
    }

    /**
     * Calls `POST /estimateFee` to estimate execution and forwarding fees for a message.
     */
    suspend fun estimateFee(
        address: Address,
        bodyBase64: String,
        initCodeBase64: String? = null,
        initDataBase64: String? = null,
        ignoreChksig: Boolean = true
    ): EstimateFeeResult {
        val encodedBody = json.encodeToString(
            V3EstimateFeeRequest.serializer(),
            V3EstimateFeeRequest(
                address = address.toUserFriendly(),
                body = bodyBase64,
                initCode = initCodeBase64,
                initData = initDataBase64,
                ignoreChksig = ignoreChksig
            )
        )
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.post("$baseUrl/estimateFee") {
                    contentType(ContentType.Application.Json)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                    setBody(encodedBody)
                }
            }
            decodeResponse<V3EstimateFeeResponseDto>(response)
        }
        return EstimateFeeResult(
            sourceFees = dto.sourceFees.toModel(),
            destinationFees = dto.destinationFees.map { it.toModel() }
        )
    }

    /**
     * Calls `POST /message` to broadcast a signed external message BoC (base64).
     */
    suspend fun sendMessage(bocBase64: String): SendMessageResult {
        require(bocBase64.isNotBlank()) { "bocBase64 must not be blank" }
        val encodedBody = json.encodeToString(
            V3SendMessageRequest.serializer(),
            V3SendMessageRequest(boc = bocBase64)
        )
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.post("$baseUrl/message") {
                    contentType(ContentType.Application.Json)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                    setBody(encodedBody)
                }
            }
            decodeResponse<V3SendMessageResponseDto>(response)
        }
        return SendMessageResult(
            messageHash = dto.messageHash,
            messageHashNorm = dto.messageHashNorm
        )
    }

    override fun close() {
        if (ownsClient) {
            httpClient.close()
        }
    }

    private suspend inline fun <T> executeRequest(block: () -> T): T {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        }
    }

    private suspend fun readResponseBody(response: HttpResponse): String {
        val bodyText = executeRequest { response.bodyAsText() }
        if (!response.status.isSuccess()) {
            val parsedError = runCatching {
                json.decodeFromString(V3ErrorDto.serializer(), bodyText).error
            }.getOrNull()
            throw TonApiException(
                statusCode = response.status.value,
                message = parsedError?.takeIf { it.isNotBlank() } ?: bodyText,
                retryAfterSeconds = parseRetryAfterSeconds(response)
            )
        }
        return bodyText
    }

    private suspend inline fun <reified T> decodeResponse(response: HttpResponse): T {
        val bodyText = readResponseBody(response)
        return json.decodeFromString(bodyText)
    }

    private fun Map<String, AddressBookEntryDto>.toAddressBook(): Map<String, AddressBookEntry> =
        mapValues { (_, entry) ->
            AddressBookEntry(
                userFriendly = entry.userFriendly,
                domain = entry.domain,
                interfaces = entry.interfaces
            )
        }

    private fun AccountStateDto.toModel(): V3AccountState = V3AccountState(
        address = Address.parse(address),
        balance = parseCoinsOrZero(balance),
        status = status,
        accountStateHash = accountStateHash,
        lastTransactionHash = lastTransactionHash,
        lastTransactionLt = lastTransactionLt?.toLongOrNull(),
        codeHash = codeHash,
        dataHash = dataHash,
        codeBoc = codeBoc?.takeIf { it.isNotEmpty() },
        dataBoc = dataBoc?.takeIf { it.isNotEmpty() },
        frozenHash = frozenHash,
        interfaces = interfaces
    )

    private fun WalletStateDto.toModel(): V3WalletState = V3WalletState(
        address = Address.parse(address),
        isWallet = isWallet,
        walletType = walletType,
        seqno = seqno,
        walletId = walletId,
        balance = parseCoinsOrZero(balance),
        status = status,
        codeHash = codeHash,
        lastTransactionHash = lastTransactionHash,
        lastTransactionLt = lastTransactionLt?.toLongOrNull()
    )

    private fun BlockRefDto.toModel(): V3BlockRef = V3BlockRef(
        workchain = workchain,
        shard = shard,
        seqno = seqno
    )

    private fun MessageContentDto.toModel(): V3MessageContent = V3MessageContent(
        hash = hash,
        body = body?.takeIf { it.isNotEmpty() },
        decoded = decoded
    )

    private fun MessageDto.toModel(): V3Message = V3Message(
        hash = hash,
        hashNorm = hashNorm,
        source = source?.let { Address.parseOrNull(it) },
        destination = destination?.let { Address.parseOrNull(it) },
        value = parseCoinsOrNull(value),
        fwdFee = parseCoinsOrNull(fwdFee),
        ihrFee = parseCoinsOrNull(ihrFee),
        importFee = parseCoinsOrNull(importFee),
        createdLt = createdLt?.toLongOrNull(),
        createdAt = createdAt?.toLongOrNull(),
        opcode = opcode,
        decodedOpcode = decodedOpcode,
        ihrDisabled = ihrDisabled,
        bounce = bounce,
        bounced = bounced,
        messageContent = messageContent?.toModel(),
        initState = initState?.toModel()
    )

    private fun TransactionDescriptionDto.toModel(): V3TransactionDescription = V3TransactionDescription(
        type = type,
        aborted = aborted,
        destroyed = destroyed,
        creditFirst = creditFirst,
        computeExitCode = computePh?.exitCode,
        computeSuccess = computePh?.success,
        computeGasUsed = computePh?.gasUsed?.toLongOrNull(),
        computeGasFees = parseCoinsOrNull(computePh?.gasFees),
        actionSuccess = action?.success,
        actionResultCode = action?.resultCode
    )

    private fun TransactionDto.toModel(): V3Transaction = V3Transaction(
        account = Address.parse(account),
        hash = hash,
        lt = lt.toLong(),
        now = now,
        mcBlockSeqno = mcBlockSeqno,
        traceId = traceId,
        prevTransHash = prevTransHash,
        prevTransLt = prevTransLt?.toLongOrNull(),
        origStatus = origStatus,
        endStatus = endStatus,
        totalFees = parseCoinsOrZero(totalFees),
        blockRef = blockRef?.toModel(),
        description = description?.toModel(),
        inMsg = inMsg?.toModel(),
        outMsgs = outMsgs.map { it.toModel() },
        emulated = emulated,
        finality = finality
    )

    private fun BlockDto.toModel(): V3Block = V3Block(
        workchain = workchain,
        shard = shard,
        seqno = seqno,
        rootHash = rootHash,
        fileHash = fileHash,
        globalId = globalId,
        genUtime = genUtime.toLong(),
        startLt = startLt.toLong(),
        endLt = endLt.toLong(),
        txCount = txCount,
        keyBlock = keyBlock,
        masterchainBlockRef = masterchainBlockRef?.toModel(),
        prevBlocks = prevBlocks.map { it.toModel() }
    )

    private fun FeeBreakdownDto.toModel(): FeeBreakdown = FeeBreakdown(
        inFwdFee = Coins.ofNano(inFwdFee),
        storageFee = Coins.ofNano(storageFee),
        gasFee = Coins.ofNano(gasFee),
        fwdFee = Coins.ofNano(fwdFee)
    )

    internal fun parseStackEntry(entry: V3StackItemDto): StackItem {
        val raw = entry.value?.trim()
            ?: throw IllegalArgumentException("Missing 'value' in stack entry: $entry")
        return when (entry.type) {
            "num" -> {
                val value = if (raw.startsWith("-0x", ignoreCase = true)) {
                    -raw.substring(3).toLong(16)
                } else if (raw.startsWith("0x", ignoreCase = true)) {
                    raw.substring(2).toLong(16)
                } else {
                    raw.toLong()
                }
                StackItem.Num(value)
            }
            "cell" -> StackItem.CellItem(Boc.fromBase64(raw))
            "slice" -> StackItem.SliceItem(Boc.fromBase64(raw))
            else -> throw UnsupportedOperationException("Unsupported TVM stack item type: '${entry.type}'")
        }
    }

    private fun parseCoinsOrZero(raw: String?): Coins {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.isEmpty()) Coins.ZERO else Coins.ofNano(trimmed)
    }

    private fun parseCoinsOrNull(raw: String?): Coins? {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.isEmpty()) null else Coins.ofNano(trimmed)
    }

    companion object {
        const val MAINNET_ENDPOINT = "https://toncenter.com/api/v3"
        const val TESTNET_ENDPOINT = "https://testnet.toncenter.com/api/v3"
        const val DEFAULT_ENDPOINT = MAINNET_ENDPOINT

        fun mainnet(
            apiKey: String? = null,
            httpClient: HttpClient? = null,
            retryPolicy: RetryPolicy = RetryPolicy.NONE
        ): TonCenterV3Client = TonCenterV3Client(
            baseUrl = MAINNET_ENDPOINT,
            apiKey = apiKey,
            httpClient = httpClient,
            retryPolicy = retryPolicy
        )

        fun testnet(
            apiKey: String? = null,
            httpClient: HttpClient? = null,
            retryPolicy: RetryPolicy = RetryPolicy.NONE
        ): TonCenterV3Client = TonCenterV3Client(
            baseUrl = TESTNET_ENDPOINT,
            apiKey = apiKey,
            httpClient = httpClient,
            retryPolicy = retryPolicy
        )
    }
}

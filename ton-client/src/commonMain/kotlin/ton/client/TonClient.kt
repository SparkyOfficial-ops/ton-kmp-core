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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ton.core.Address
import ton.core.Boc
import ton.core.Coins

internal expect fun createDefaultHttpClient(): HttpClient

/**
 * Ktor-based client for the TON Center HTTP API v2.
 *
 * When a custom [httpClient] is passed, the caller retains ownership of its lifecycle
 * and [close] will not close it.
 */
class TonClient(
    baseUrl: String = MAINNET_ENDPOINT,
    private val apiKey: String? = null,
    httpClient: HttpClient? = null,
    private val retryPolicy: RetryPolicy = RetryPolicy.NONE
) : AutoCloseable {

    private val baseUrl: String = baseUrl.trimEnd('/')
    private val ownsClient: Boolean = httpClient == null
    private val httpClient: HttpClient = httpClient ?: createDefaultHttpClient()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun getAddressInformation(address: Address): AddressInfo {
        val dto = executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.get("$baseUrl/getAddressInformation") {
                    parameter("address", address.toUserFriendly())
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                }
            }
            readResult<AddressInfoDto>(response, "Unknown API error")
        }
        val normalizedBalance = dto.balance.trim().ifEmpty { "0" }
        return AddressInfo(
            balance = Coins.ofNano(normalizedBalance),
            state = dto.state,
            codeBase64 = dto.code?.takeIf { it.isNotEmpty() },
            dataBase64 = dto.data?.takeIf { it.isNotEmpty() }
        )
    }

    suspend fun sendBoc(base64: String): SendBocResult {
        val encodedBody = json.encodeToString(SendBocRequest.serializer(), SendBocRequest(boc = base64))
        return executeWithRetry(retryPolicy) {
            val response = executeRequest {
                httpClient.post("$baseUrl/sendBoc") {
                    contentType(ContentType.Application.Json)
                    apiKey?.takeIf { it.isNotBlank() }?.let { header("X-API-Key", it) }
                    setBody(encodedBody)
                }
            }
            val parsed = decodeResponse<TonApiResponse<JsonElement>>(response)
            if (!parsed.ok) {
                throw TonApiException(
                    statusCode = parsed.code ?: response.status.value,
                    message = parsed.error ?: "sendBoc failed",
                    retryAfterSeconds = parseRetryAfterSeconds(response)
                )
            }
            SendBocResult(ok = true, rawResult = parsed.result?.toString())
        }
    }

    /**
     * Calls `/runGetMethod` on TON Center HTTP API v2.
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
                is StackItem.Num -> JsonArray(listOf(JsonPrimitive("num"), JsonPrimitive(item.value.toString())))
                is StackItem.CellItem -> JsonArray(
                    listOf(JsonPrimitive("tvm.Cell"), JsonPrimitive(Boc.toBase64(item.cell)))
                )
                is StackItem.SliceItem -> JsonArray(
                    listOf(JsonPrimitive("tvm.Slice"), JsonPrimitive(Boc.toBase64(item.cell)))
                )
            }
        }
        val encodedBody = json.encodeToString(
            RunGetMethodRequest.serializer(),
            RunGetMethodRequest(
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
            readResult<RunGetMethodDto>(response, "runGetMethod failed")
        }
        val items = dto.stack.map { entry -> parseStackEntry(entry) }
        return GetMethodResult(
            gasUsed = dto.gasUsed,
            exitCode = dto.exitCode,
            stack = items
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
            throw TonApiException(
                statusCode = response.status.value,
                message = bodyText,
                retryAfterSeconds = parseRetryAfterSeconds(response)
            )
        }
        return bodyText
    }

    private suspend inline fun <reified T> decodeResponse(response: HttpResponse): T {
        val bodyText = readResponseBody(response)
        return json.decodeFromString(bodyText)
    }

    private suspend inline fun <reified T : Any> readResult(
        response: HttpResponse,
        fallbackError: String
    ): T {
        val parsed = decodeResponse<TonApiResponse<T>>(response)
        val result = parsed.result
        if (!parsed.ok || result == null) {
            throw TonApiException(
                statusCode = parsed.code ?: response.status.value,
                message = parsed.error ?: fallbackError,
                retryAfterSeconds = parseRetryAfterSeconds(response)
            )
        }
        return result
    }

    internal fun parseStackEntry(entry: JsonArray): StackItem {
        require(entry.size >= 2) { "Malformed stack entry: $entry" }
        return when (val type = entry[0].jsonPrimitive.content) {
            "num" -> {
                val raw = entry[1].jsonPrimitive.content.trim()
                val value = if (raw.startsWith("-0x", ignoreCase = true)) {
                    -raw.substring(3).toLong(16)
                } else if (raw.startsWith("0x", ignoreCase = true)) {
                    raw.substring(2).toLong(16)
                } else {
                    raw.toLong()
                }
                StackItem.Num(value)
            }
            "cell" -> {
                val b64 = entry[1].jsonObject["bytes"]?.jsonPrimitive?.content
                    ?: throw IllegalArgumentException("Missing 'bytes' in cell stack entry: $entry")
                StackItem.CellItem(Boc.fromBase64(b64))
            }
            "slice" -> {
                val b64 = entry[1].jsonObject["bytes"]?.jsonPrimitive?.content
                    ?: throw IllegalArgumentException("Missing 'bytes' in slice stack entry: $entry")
                StackItem.SliceItem(Boc.fromBase64(b64))
            }
            else -> throw UnsupportedOperationException("Unsupported TVM stack item type: '$type'")
        }
    }

    companion object {
        const val MAINNET_ENDPOINT = "https://toncenter.com/api/v2"
        const val TESTNET_ENDPOINT = "https://testnet.toncenter.com/api/v2"
        const val DEFAULT_ENDPOINT = MAINNET_ENDPOINT

        fun mainnet(
            apiKey: String? = null,
            httpClient: HttpClient? = null,
            retryPolicy: RetryPolicy = RetryPolicy.NONE
        ): TonClient = TonClient(
            baseUrl = MAINNET_ENDPOINT,
            apiKey = apiKey,
            httpClient = httpClient,
            retryPolicy = retryPolicy
        )

        fun testnet(
            apiKey: String? = null,
            httpClient: HttpClient? = null,
            retryPolicy: RetryPolicy = RetryPolicy.NONE
        ): TonClient = TonClient(
            baseUrl = TESTNET_ENDPOINT,
            apiKey = apiKey,
            httpClient = httpClient,
            retryPolicy = retryPolicy
        )
    }
}

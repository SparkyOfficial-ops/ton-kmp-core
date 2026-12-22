package ton.client

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ton.core.Address
import ton.core.Boc
import ton.core.Coins

internal expect fun createDefaultHttpClient(): HttpClient

/**
 * Bare-minimum wrapper over TON Center HTTP API v2.
 *
 * No retries, no endpoint rotation, no API v3, no ADNL/liteserver.
 * If toncenter.com returns 429 Too Many Requests, that is now your problem.
 */
class TonClient(
    private val baseUrl: String = DEFAULT_ENDPOINT,
    private val apiKey: String? = null,
    private val httpClient: HttpClient = createDefaultHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun getAddressInformation(address: Address): AddressInfo {
        val response = httpClient.get("$baseUrl/getAddressInformation") {
            parameter("address", address.toUserFriendly())
            apiKey?.let { header("X-API-Key", it) }
        }
        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw TonApiException(response.status.value, bodyText)
        }

        val parsed = json.decodeFromString<TonApiResponse<AddressInfoDto>>(bodyText)
        if (!parsed.ok || parsed.result == null) {
            throw TonApiException(parsed.code ?: response.status.value, parsed.error ?: "Unknown API error")
        }

        val dto = parsed.result
        return AddressInfo(
            balance = Coins.ofNano(dto.balance.toLong()),
            state = dto.state,
            codeBase64 = dto.code?.takeIf { it.isNotEmpty() },
            dataBase64 = dto.data?.takeIf { it.isNotEmpty() }
        )
    }

    suspend fun sendBoc(base64: String): SendBocResult {
        val response = httpClient.post("$baseUrl/sendBoc") {
            contentType(ContentType.Application.Json)
            apiKey?.let { header("X-API-Key", it) }
            setBody(json.encodeToString(SendBocRequest.serializer(), SendBocRequest(boc = base64)))
        }
        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw TonApiException(response.status.value, bodyText)
        }

        val parsed = json.decodeFromString<TonApiResponse<kotlinx.serialization.json.JsonElement>>(bodyText)
        if (!parsed.ok) {
            throw TonApiException(parsed.code ?: response.status.value, parsed.error ?: "sendBoc failed")
        }
        return SendBocResult(ok = true, rawResult = parsed.result?.toString())
    }

    /**
     * Calls `/runGetMethod` on HTTP API v2.
     *
     * Response stack parser supports `num` and `cell` only.
     * Encountering `tuple` (or anything fancier) throws [NotImplementedError].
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
            }
        }

        val response = httpClient.post("$baseUrl/runGetMethod") {
            contentType(ContentType.Application.Json)
            apiKey?.let { header("X-API-Key", it) }
            setBody(
                json.encodeToString(
                    RunGetMethodRequest.serializer(),
                    RunGetMethodRequest(
                        address = address.toUserFriendly(),
                        method = method,
                        stack = encodedStack
                    )
                )
            )
        }
        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw TonApiException(response.status.value, bodyText)
        }

        val parsed = json.decodeFromString<TonApiResponse<RunGetMethodDto>>(bodyText)
        if (!parsed.ok || parsed.result == null) {
            throw TonApiException(parsed.code ?: response.status.value, parsed.error ?: "runGetMethod failed")
        }

        val dto = parsed.result
        val items = dto.stack.map { entry -> parseStackEntry(entry) }
        return GetMethodResult(
            gasUsed = dto.gasUsed,
            exitCode = dto.exitCode,
            stack = items
        )
    }

    fun close() {
        httpClient.close()
    }

    internal fun parseStackEntry(entry: JsonArray): StackItem {
        require(entry.size >= 2) { "Malformed stack entry: $entry" }
        return when (val type = entry[0].jsonPrimitive.content) {
            "num" -> {
                val raw = entry[1].jsonPrimitive.content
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
            "tuple" -> throw NotImplementedError("someday")
            else -> throw UnsupportedOperationException("Unsupported TVM stack item type: '$type'")
        }
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://toncenter.com/api/v2"
    }
}

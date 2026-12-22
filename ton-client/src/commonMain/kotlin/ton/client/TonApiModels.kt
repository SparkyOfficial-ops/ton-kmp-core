package ton.client

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import ton.core.Cell
import ton.core.Coins

class TonApiException(
    val statusCode: Int,
    override val message: String
) : RuntimeException("TON HTTP API error ($statusCode): $message")

data class AddressInfo(
    val balance: Coins,
    val state: String,
    val codeBase64: String?,
    val dataBase64: String?
)

data class SendBocResult(
    val ok: Boolean,
    val rawResult: String?
)

sealed interface StackItem {
    data class Num(val value: Long) : StackItem
    data class CellItem(val cell: Cell) : StackItem
}

data class GetMethodResult(
    val gasUsed: Long,
    val exitCode: Int,
    val stack: List<StackItem>
)

@Serializable
internal data class TonApiResponse<T>(
    val ok: Boolean,
    val result: T? = null,
    val error: String? = null,
    val code: Int? = null
)

@Serializable
internal data class AddressInfoDto(
    val balance: String = "0",
    val state: String = "uninitialized",
    val code: String? = null,
    val data: String? = null
)

@Serializable
internal data class SendBocRequest(
    val boc: String
)

@Serializable
internal data class RunGetMethodRequest(
    val address: String,
    val method: String,
    val stack: List<JsonArray> = emptyList()
)

@Serializable
internal data class RunGetMethodDto(
    @SerialName("gas_used") val gasUsed: Long = 0L,
    @SerialName("exit_code") val exitCode: Int = 0,
    val stack: List<JsonArray> = emptyList()
)

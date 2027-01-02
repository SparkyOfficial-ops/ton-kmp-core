package ton.client

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import ton.core.Address
import ton.core.Cell
import ton.core.Coins
import ton.core.toBocBase64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TonClientTest {

    private val sampleAddr = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N")

    @Test
    fun getAddressInformationHandles128BitBalanceAndApiKeyHeader() = runTest {
        var capturedUrl = ""
        var capturedApiKey: String? = null

        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedApiKey = request.headers["X-API-Key"]
            respond(
                content = """
                    {
                      "ok": true,
                      "result": {
                        "balance": "12345678901234567890123456789",
                        "state": "active",
                        "code": "te6ccg==",
                        "data": ""
                      }
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val httpClient = HttpClient(mockEngine)
        val client = TonClient.testnet(apiKey = "secret-key", httpClient = httpClient)
        val info = client.getAddressInformation(sampleAddr)

        assertTrue(capturedUrl.startsWith("${TonClient.TESTNET_ENDPOINT}/getAddressInformation"))
        assertEquals("secret-key", capturedApiKey)
        assertEquals(Coins.ofNano("12345678901234567890123456789"), info.balance)
        assertEquals("active", info.state)
        assertEquals("te6ccg==", info.codeBase64)
        assertEquals(null, info.dataBase64)

        // Closing TonClient must NOT close the caller-owned HttpClient
        client.close()
        val secondCall = TonClient.mainnet(httpClient = httpClient).getAddressInformation(sampleAddr)
        assertEquals("active", secondCall.state)
        httpClient.close()
    }

    @Test
    fun sendBocSuccessAndApiError() = runTest {
        var attempt = 0
        val mockEngine = MockEngine {
            attempt++
            if (attempt == 1) {
                respond(
                    content = """{"ok": true, "result": {"@type": "ok"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            } else {
                respond(
                    content = """{"ok": false, "code": 500, "error": "LITE_SERVER_UNKNOWN"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            }
        }

        val httpClient = HttpClient(mockEngine)
        val client = TonClient.mainnet(httpClient = httpClient)

        val ok = client.sendBoc("te6ccg==")
        assertTrue(ok.ok)

        val err = assertFailsWith<TonApiException> {
            client.sendBoc("te6ccg==")
        }
        assertEquals(500, err.statusCode)
        assertEquals("LITE_SERVER_UNKNOWN", err.message)
        httpClient.close()
    }

    @Test
    fun rateLimit429ExposesRetryAfterSeconds() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = """{"ok": false, "error": "Ratelimit exceed"}""",
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                    HttpHeaders.RetryAfter to listOf("12")
                )
            )
        }

        val httpClient = HttpClient(mockEngine)
        val client = TonClient.mainnet(httpClient = httpClient)

        val err = assertFailsWith<TonApiException> {
            client.getAddressInformation(sampleAddr)
        }
        assertEquals(429, err.statusCode)
        assertEquals(12L, err.retryAfterSeconds)
        httpClient.close()
    }

    @Test
    fun runGetMethodParsesNumCellSliceAndRejectsUnsupportedTypes() = runTest {
        val sampleCell = Cell.build { storeUint(0xCAFEBABEL, 32) }
        val cellB64 = sampleCell.toBocBase64()

        val mockEngine = MockEngine { request ->
            val body = (request.body as TextContent).text
            assertTrue(request.url.encodedPath.endsWith("/runGetMethod"))
            if (body.contains("unsupported")) {
                respond(
                    content = """
                        {
                          "ok": true,
                          "result": {
                            "gas_used": 100,
                            "exit_code": 0,
                            "stack": [["tuple", {"elements": []}]]
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            } else {
                respond(
                    content = """
                        {
                          "ok": true,
                          "result": {
                            "gas_used": 1234,
                            "exit_code": 0,
                            "stack": [
                              ["num", "0x2a"],
                              ["num", "-0x10"],
                              ["cell", {"bytes": "$cellB64"}],
                              ["slice", {"bytes": "$cellB64"}]
                            ]
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            }
        }

        val httpClient = HttpClient(mockEngine)
        val client = TonClient.mainnet(httpClient = httpClient)

        val result = client.runGetMethod(
            address = sampleAddr,
            method = "seqno",
            stack = listOf(StackItem.Num(1L), StackItem.CellItem(sampleCell))
        )
        assertEquals(1234L, result.gasUsed)
        assertEquals(0, result.exitCode)
        assertEquals(4, result.stack.size)
        assertEquals(StackItem.Num(42L), result.stack[0])
        assertEquals(StackItem.Num(-16L), result.stack[1])
        assertContentEquals(sampleCell.hash(), (result.stack[2] as StackItem.CellItem).cell.hash())
        assertContentEquals(sampleCell.hash(), (result.stack[3] as StackItem.SliceItem).cell.hash())

        assertFailsWith<UnsupportedOperationException> {
            client.runGetMethod(sampleAddr, "unsupported")
        }
        httpClient.close()
    }

    @Test
    fun cancellationExceptionPropagatesUnwrapped() = runTest {
        val mockEngine = MockEngine {
            throw CancellationException("caller cancelled")
        }
        val httpClient = HttpClient(mockEngine)
        val client = TonClient.mainnet(httpClient = httpClient)

        assertFailsWith<CancellationException> {
            client.getAddressInformation(sampleAddr)
        }
        httpClient.close()
    }

    @Test
    fun retries429AndTransient503WhenRetryPolicyEnabled() = runTest {
        var attempts = 0
        val mockEngine = MockEngine {
            attempts++
            when (attempts) {
                1 -> respond(
                    content = """{"ok": false, "error": "Ratelimit exceed"}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                        HttpHeaders.RetryAfter to listOf("1")
                    )
                )
                2 -> respond(
                    content = """{"ok": false, "error": "Service unavailable"}""",
                    status = HttpStatusCode.ServiceUnavailable,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
                else -> respond(
                    content = """{"ok": true, "result": {"balance": "500000000", "state": "active"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            }
        }

        val httpClient = HttpClient(mockEngine)
        val policy = RetryPolicy(
            maxRetries = 3,
            initialDelayMillis = 100L,
            maxDelayMillis = 2_000L,
            jitterFactor = 0.0
        )
        val client = TonClient.mainnet(httpClient = httpClient, retryPolicy = policy)

        val info = client.getAddressInformation(sampleAddr)
        assertEquals(3, attempts)
        assertEquals(Coins.ofNano(500_000_000L), info.balance)
        assertEquals("active", info.state)
        httpClient.close()
    }
}

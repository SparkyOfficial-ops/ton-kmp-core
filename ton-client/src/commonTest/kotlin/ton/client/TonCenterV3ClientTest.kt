package ton.client

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TonCenterV3ClientTest {

    private val testnetWallet = Address.parse("0QCqFrX1DL5i1EVSvFaINW8ky9znid3UeTiuZADs4p1gKp-l")
    private val testnetMerchant = Address.parse("0QAhYezwqprK9AFG4A0sLMH1IID-XdkvhaGG1hk6XUKXvz0Q")

    @Test
    fun accountStatesParsesTestnetFixtureAndMultipleAddresses() = runTest {
        var capturedAddresses: List<String> = emptyList()
        var capturedIncludeBoc: String? = null
        var capturedApiKey: String? = null

        val engine = MockEngine { request ->
            assertEquals("/api/v3/accountStates", request.url.encodedPath)
            capturedAddresses = request.url.parameters.getAll("address").orEmpty()
            capturedIncludeBoc = request.url.parameters["include_boc"]
            capturedApiKey = request.headers["X-API-Key"]
            respond(
                content = """
                    {
                      "accounts": [
                        {
                          "address": "0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A",
                          "account_state_hash": "TGLBPU0Bqm6UTXSqJveGyNExYjaDYfUuPV29xitqQyo=",
                          "balance": "1848138509",
                          "extra_currencies": {},
                          "status": "active",
                          "last_transaction_hash": "y7BsPoeYtswbrst82yPwL4JOH8CKwBgm/IXGXfbVxAA=",
                          "last_transaction_lt": "120110459000001",
                          "data_hash": "fQs/Yp7/qN+kTKmxdbvJxDmnunGpqwHSpBrvoWi3g9A=",
                          "code_hash": "/rX/aCDi/w2Ug+fg1iyBfYRniftK5YDIeIZtlZ2r1cA=",
                          "data_boc": "te6ccgEBAQEAKwAAUQAAAAMpqaMXgYrjVu29QxvdcbHhcxUDZA9JaPreHZF31GvE6QphlUpA",
                          "code_boc": "",
                          "interfaces": ["wallet_v4r2"]
                        }
                      ],
                      "address_book": {
                        "0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A": {
                          "user_friendly": "0QCqFrX1DL5i1EVSvFaINW8ky9znid3UeTiuZADs4p1gKp-l",
                          "domain": null,
                          "interfaces": ["wallet_v4r2"]
                        }
                      },
                      "metadata": {}
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(apiKey = "v3-key", httpClient = httpClient)
        val result = client.accountStates(listOf(testnetWallet, testnetMerchant), includeBoc = true)

        assertEquals(2, capturedAddresses.size)
        assertEquals("true", capturedIncludeBoc)
        assertEquals("v3-key", capturedApiKey)
        assertEquals(1, result.accounts.size)

        val account = result.accounts.single()
        assertEquals(testnetWallet.toRaw(), account.address.toRaw())
        assertEquals(Coins.ofNano(1_848_138_509L), account.balance)
        assertEquals("active", account.status)
        assertEquals(120_110_459_000_001L, account.lastTransactionLt)
        assertEquals("te6ccgEBAQEAKwAAUQAAAAMpqaMXgYrjVu29QxvdcbHhcxUDZA9JaPreHZF31GvE6QphlUpA", account.dataBoc)
        assertNull(account.codeBoc)
        assertEquals(listOf("wallet_v4r2"), account.interfaces)

        val bookEntry = result.addressBook["0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A"]
        assertNotNull(bookEntry)
        assertEquals("0QCqFrX1DL5i1EVSvFaINW8ky9znid3UeTiuZADs4p1gKp-l", bookEntry.userFriendly)

        // Closing TonCenterV3Client must not close caller-owned HttpClient.
        client.close()
        assertEquals(1, TonCenterV3Client.testnet(httpClient = httpClient).accountStates(listOf(testnetWallet)).accounts.size)
        httpClient.close()
    }

    @Test
    fun walletStatesParsesWalletMetadata() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/api/v3/walletStates", request.url.encodedPath)
            respond(
                content = """
                    {
                      "wallets": [
                        {
                          "address": "0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A",
                          "is_wallet": true,
                          "pq_keys_published": false,
                          "wallet_type": "wallet v4 r2",
                          "seqno": 3,
                          "wallet_id": 698983191,
                          "balance": "1848138509",
                          "status": "active",
                          "code_hash": "/rX/aCDi/w2Ug+fg1iyBfYRniftK5YDIeIZtlZ2r1cA=",
                          "last_transaction_hash": "y7BsPoeYtswbrst82yPwL4JOH8CKwBgm/IXGXfbVxAA=",
                          "last_transaction_lt": "120110459000001"
                        }
                      ],
                      "address_book": {},
                      "metadata": {}
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(httpClient = httpClient)
        val response = client.walletStates(listOf(testnetWallet))

        val wallet = response.wallets.single()
        assertTrue(wallet.isWallet)
        assertEquals("wallet v4 r2", wallet.walletType)
        assertEquals(3L, wallet.seqno)
        assertEquals(698_983_191L, wallet.walletId)
        assertEquals(Coins.ofNano(1_848_138_509L), wallet.balance)
        assertEquals(120_110_459_000_001L, wallet.lastTransactionLt)
        httpClient.close()
    }

    @Test
    fun transactionsParsesInMsgOutMsgsAndPhases() = runTest {
        var capturedLimit: String? = null
        var capturedSort: String? = null

        val engine = MockEngine { request ->
            assertEquals("/api/v3/transactions", request.url.encodedPath)
            capturedLimit = request.url.parameters["limit"]
            capturedSort = request.url.parameters["sort"]
            respond(
                content = """
                    {
                      "transactions": [
                        {
                          "account": "0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A",
                          "hash": "y7BsPoeYtswbrst82yPwL4JOH8CKwBgm/IXGXfbVxAA=",
                          "lt": "120110459000001",
                          "now": 1798820271,
                          "mc_block_seqno": 108137740,
                          "trace_id": "y7BsPoeYtswbrst82yPwL4JOH8CKwBgm/IXGXfbVxAA=",
                          "prev_trans_hash": "OXfiKSxNGMH+4XigmdNdc9NoG5hc3JJtcCgrJ5cRd6E=",
                          "prev_trans_lt": "120109746000001",
                          "orig_status": "active",
                          "end_status": "active",
                          "total_fees": "353436",
                          "description": {
                            "type": "ord",
                            "aborted": false,
                            "destroyed": false,
                            "credit_first": true,
                            "compute_ph": {
                              "success": true,
                              "gas_fees": "220534",
                              "gas_used": "3308",
                              "exit_code": 0
                            },
                            "action": {
                              "success": true,
                              "result_code": 0
                            }
                          },
                          "block_ref": {
                            "workchain": 0,
                            "shard": "8000000000000000",
                            "seqno": 113466425
                          },
                          "in_msg": {
                            "hash": "Hz2cGsyjKd3Rhyv8p/OUCQiTweQJ1jIB7k9xw1W2+/w=",
                            "source": null,
                            "destination": "0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A",
                            "value": null,
                            "import_fee": "0",
                            "opcode": "0x600a3ad9",
                            "hash_norm": "IOL3gNdygJqOqRXPhvSbMut0DnGFfWHALnXRy+TdOZ8="
                          },
                          "out_msgs": [
                            {
                              "hash": "HoK4i4P9ULExR0UxdOplrkhZaK1bpbNMum1k70KBg8I=",
                              "source": "0:AA16B5F50CBE62D44552BC5688356F24CBDCE789DDD47938AE6400ECE29D602A",
                              "destination": "0:2161ECF0AA9ACAF40146E00D2C2CC1F52080FE5DD92F85A186D6193A5D4297BF",
                              "value": "20000000",
                              "fwd_fee": "44446",
                              "ihr_fee": "0",
                              "created_lt": "120110459000002",
                              "created_at": "1798820271",
                              "opcode": "0x00000000",
                              "decoded_opcode": "text_comment",
                              "ihr_disabled": true,
                              "bounce": false,
                              "bounced": false,
                              "message_content": {
                                "hash": "8SXlV/rzYSX1UZN2ZIEoI4Wwnwai+8zYlw2z8lkVMIU=",
                                "body": "te6cckEBAQEAFAAAJAAAAABwYXktOWQ5N2VmNjIzNnV68y0=",
                                "decoded": {"@type": "text_comment", "comment": "pay-9d97ef6236"}
                              }
                            }
                          ],
                          "emulated": false,
                          "finality": "finalized"
                        }
                      ],
                      "address_book": {}
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(httpClient = httpClient)
        val response = client.transactions(account = testnetWallet, limit = 1, sort = SortOrder.ASC)

        assertEquals("1", capturedLimit)
        assertEquals("asc", capturedSort)

        val tx = response.transactions.single()
        assertEquals(120_110_459_000_001L, tx.lt)
        assertEquals(1_798_820_271L, tx.now)
        assertEquals(Coins.ofNano(353_436L), tx.totalFees)
        assertEquals(0, tx.description?.computeExitCode)
        assertEquals(Coins.ofNano(220_534L), tx.description?.computeGasFees)
        assertEquals(true, tx.description?.actionSuccess)
        assertFalse(tx.emulated)
        assertEquals("finalized", tx.finality)

        assertNull(tx.inMsg?.source)
        assertEquals("IOL3gNdygJqOqRXPhvSbMut0DnGFfWHALnXRy+TdOZ8=", tx.inMsg?.hashNorm)

        val outMsg = tx.outMsgs.single()
        assertEquals(testnetMerchant.toRaw(), outMsg.destination?.toRaw())
        assertEquals(Coins.ofNano(20_000_000L), outMsg.value)
        assertEquals("text_comment", outMsg.decodedOpcode)
        assertEquals("te6cckEBAQEAFAAAJAAAAABwYXktOWQ5N2VmNjIzNnV68y0=", outMsg.messageContent?.body)
        httpClient.close()
    }

    @Test
    fun blocksParsesStringTimestampsAndPrevBlocks() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/api/v3/blocks", request.url.encodedPath)
            assertEquals("-1", request.url.parameters["workchain"])
            respond(
                content = """
                    {
                      "blocks": [
                        {
                          "workchain": -1,
                          "shard": "8000000000000000",
                          "seqno": 108339824,
                          "root_hash": "hiwDrmBZOg9YKds91vC6mvwCkMLHnmRVWwtSCZTv+WM=",
                          "file_hash": "eRXJawNco8foFqjsE4XIl7Xboc6Xf9zlZKwA9cw+DIk=",
                          "global_id": -3,
                          "key_block": false,
                          "gen_utime": "1798900997",
                          "start_lt": "120312585000000",
                          "end_lt": "120312585000004",
                          "tx_count": 3,
                          "masterchain_block_ref": {
                            "workchain": -1,
                            "shard": "8000000000000000",
                            "seqno": 108339824
                          },
                          "prev_blocks": [
                            {
                              "workchain": -1,
                              "shard": "8000000000000000",
                              "seqno": 108339823
                            }
                          ]
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(httpClient = httpClient)
        val response = client.blocks(workchain = -1, limit = 1)

        val block = response.blocks.single()
        assertEquals(-1, block.workchain)
        assertEquals(108_339_824L, block.seqno)
        assertEquals(-3, block.globalId)
        assertEquals(1_798_900_997L, block.genUtime)
        assertEquals(120_312_585_000_000L, block.startLt)
        assertEquals(120_312_585_000_004L, block.endLt)
        assertEquals(3, block.txCount)
        assertEquals(108_339_823L, block.prevBlocks.single().seqno)
        httpClient.close()
    }

    @Test
    fun rejectsEmptyAddressesAndPropagatesCancellation() = runTest {
        val engine = MockEngine {
            throw CancellationException("cancelled")
        }
        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.mainnet(httpClient = httpClient)

        assertFailsWith<IllegalArgumentException> {
            client.accountStates(emptyList())
        }
        assertFailsWith<IllegalArgumentException> {
            client.walletStates(emptyList())
        }
        assertFailsWith<CancellationException> {
            client.blocks(limit = 1)
        }
        httpClient.close()
    }

    @Test
    fun runGetMethodEncodesObjectStackAndParsesResponse() = runTest {
        val sampleCell = Cell.build { storeUint(0xDEADBEEFL, 32) }
        val cellB64 = sampleCell.toBocBase64()
        var capturedBody = ""

        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v3/runGetMethod", request.url.encodedPath)
            capturedBody = (request.body as TextContent).text
            if (capturedBody.contains("unsupported")) {
                respond(
                    content = """{"gas_used": 100, "exit_code": 0, "stack": [{"type": "tuple", "value": "[]"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            } else {
                respond(
                    content = """
                        {
                          "gas_used": 769,
                          "exit_code": 0,
                          "stack": [
                            {"type": "num", "value": "0x3"},
                            {"type": "num", "value": "-0x10"},
                            {"type": "cell", "value": "$cellB64"},
                            {"type": "slice", "value": "$cellB64"}
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            }
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(httpClient = httpClient)

        val result = client.runGetMethod(
            address = testnetWallet,
            method = "seqno",
            stack = listOf(StackItem.Num(7L), StackItem.SliceItem(sampleCell))
        )
        assertTrue(capturedBody.contains("\"type\":\"num\""))
        assertTrue(capturedBody.contains("\"type\":\"slice\""))
        assertEquals(769L, result.gasUsed)
        assertEquals(0, result.exitCode)
        assertEquals(StackItem.Num(3L), result.stack[0])
        assertEquals(StackItem.Num(-16L), result.stack[1])
        assertContentEquals(sampleCell.hash(), (result.stack[2] as StackItem.CellItem).cell.hash())
        assertContentEquals(sampleCell.hash(), (result.stack[3] as StackItem.SliceItem).cell.hash())

        assertFailsWith<UnsupportedOperationException> {
            client.runGetMethod(testnetWallet, "unsupported")
        }
        httpClient.close()
    }

    @Test
    fun estimateFeeParsesSourceAndDestinationFees() = runTest {
        var capturedBody = ""

        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v3/estimateFee", request.url.encodedPath)
            capturedBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "source_fees": {
                        "in_fwd_fee": 66667,
                        "storage_fee": 3660,
                        "gas_fee": 220534,
                        "fwd_fee": 44446
                      },
                      "destination_fees": [
                        {
                          "in_fwd_fee": 0,
                          "storage_fee": 12,
                          "gas_fee": 1000,
                          "fwd_fee": 0
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(httpClient = httpClient)
        val estimate = client.estimateFee(
            address = testnetWallet,
            bodyBase64 = "te6cckEBAQEAFAAAJAAAAABwYXktOWQ5N2VmNjIzNnV68y0=",
            ignoreChksig = true
        )

        assertTrue(capturedBody.contains("\"ignore_chksig\":true"))
        assertFalse(capturedBody.contains("init_code"))
        assertEquals(Coins.ofNano(66_667L), estimate.sourceFees.inFwdFee)
        assertEquals(Coins.ofNano(3_660L), estimate.sourceFees.storageFee)
        assertEquals(Coins.ofNano(220_534L), estimate.sourceFees.gasFee)
        assertEquals(Coins.ofNano(44_446L), estimate.sourceFees.fwdFee)
        assertEquals(Coins.ofNano(335_307L), estimate.sourceFees.total)
        assertEquals(Coins.ofNano(1_012L), estimate.destinationFees.single().total)
        httpClient.close()
    }

    @Test
    fun sendMessageReturnsHashesAndHandlesErrorsWithRetryAfter() = runTest {
        var attempt = 0
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v3/message", request.url.encodedPath)
            attempt++
            when (attempt) {
                1 -> respond(
                    content = """{"message_hash": "Hz2cGsyjKd3Rhyv8p/OUCQiTweQJ1jIB7k9xw1W2+/w=", "message_hash_norm": "IOL3gNdygJqOqRXPhvSbMut0DnGFfWHALnXRy+TdOZ8="}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
                2 -> respond(
                    content = """{"error": "INVALID_BAG_OF_CELLS: bad boc"}""",
                    status = HttpStatusCode.UnprocessableEntity,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
                else -> respond(
                    content = """{"error": "Ratelimit exceed"}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                        HttpHeaders.RetryAfter to listOf("7")
                    )
                )
            }
        }

        val httpClient = HttpClient(engine)
        val client = TonCenterV3Client.testnet(httpClient = httpClient)

        val sent = client.sendMessage("te6cckEBAQEAFAAAJAAAAABwYXktOWQ5N2VmNjIzNnV68y0=")
        assertEquals("Hz2cGsyjKd3Rhyv8p/OUCQiTweQJ1jIB7k9xw1W2+/w=", sent.messageHash)
        assertEquals("IOL3gNdygJqOqRXPhvSbMut0DnGFfWHALnXRy+TdOZ8=", sent.messageHashNorm)

        val invalidErr = assertFailsWith<TonApiException> {
            client.sendMessage("invalid")
        }
        assertEquals(422, invalidErr.statusCode)
        assertEquals("INVALID_BAG_OF_CELLS: bad boc", invalidErr.message)
        assertNull(invalidErr.retryAfterSeconds)

        val rateLimitErr = assertFailsWith<TonApiException> {
            client.sendMessage("te6ccg==")
        }
        assertEquals(429, rateLimitErr.statusCode)
        assertEquals(7L, rateLimitErr.retryAfterSeconds)

        assertFailsWith<IllegalArgumentException> {
            client.sendMessage("   ")
        }
        httpClient.close()
    }

    @Test
    fun retries429And502ThenRecoversAndStopsOn422() = runTest {
        var attempts = 0
        val engine = MockEngine { request ->
            attempts++
            if (request.url.encodedPath.endsWith("/message")) {
                respond(
                    content = """{"error": "INVALID_BAG_OF_CELLS"}""",
                    status = HttpStatusCode.UnprocessableEntity,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            } else {
                when (attempts) {
                    1 -> respond(
                        content = """{"error": "Ratelimit exceed"}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            HttpHeaders.RetryAfter to listOf("2")
                        )
                    )
                    2 -> respond(
                        content = """{"error": "Bad gateway"}""",
                        status = HttpStatusCode.BadGateway,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                    else -> respond(
                        content = """{"blocks": []}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }
            }
        }

        val httpClient = HttpClient(engine)
        val policy = RetryPolicy(
            maxRetries = 3,
            initialDelayMillis = 50L,
            maxDelayMillis = 5_000L,
            jitterFactor = 0.0
        )
        val client = TonCenterV3Client.testnet(httpClient = httpClient, retryPolicy = policy)

        val blocks = client.blocks(limit = 1)
        assertEquals(3, attempts)
        assertTrue(blocks.blocks.isEmpty())

        // 422 must fail immediately without retrying.
        val err = assertFailsWith<TonApiException> {
            client.sendMessage("bad-boc")
        }
        assertEquals(422, err.statusCode)
        assertEquals(4, attempts)
        httpClient.close()
    }
}

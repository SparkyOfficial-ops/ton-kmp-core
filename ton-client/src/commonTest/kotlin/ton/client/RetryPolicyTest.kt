package ton.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RetryPolicyTest {

    @Test
    fun validatesConfigurationBounds() {
        assertFailsWith<IllegalArgumentException> { RetryPolicy(maxRetries = -1) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy(initialDelayMillis = -1L) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy(initialDelayMillis = 2_000L, maxDelayMillis = 1_000L) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy(backoffFactor = 0.5) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy(backoffFactor = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy(jitterFactor = -0.1) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy(jitterFactor = 1.1) }
        assertFailsWith<IllegalArgumentException> { RetryPolicy.DEFAULT.calculateDelayMillis(attempt = -1) }
    }

    @Test
    fun computesExponentialBackoffWithCapAndJitter() {
        val noJitter = RetryPolicy(
            initialDelayMillis = 500L,
            maxDelayMillis = 3_000L,
            backoffFactor = 2.0,
            jitterFactor = 0.0
        )
        assertEquals(500L, noJitter.calculateDelayMillis(attempt = 0))
        assertEquals(1_000L, noJitter.calculateDelayMillis(attempt = 1))
        assertEquals(2_000L, noJitter.calculateDelayMillis(attempt = 2))
        assertEquals(3_000L, noJitter.calculateDelayMillis(attempt = 3))
        assertEquals(3_000L, noJitter.calculateDelayMillis(attempt = 10))

        val withJitter = RetryPolicy(
            initialDelayMillis = 1_000L,
            maxDelayMillis = 5_000L,
            backoffFactor = 2.0,
            jitterFactor = 0.25
        )
        assertEquals(750L, withJitter.calculateDelayMillis(attempt = 0, randomUnit = { 0.0 }))
        assertEquals(1_000L, withJitter.calculateDelayMillis(attempt = 0, randomUnit = { 0.5 }))
        assertEquals(1_250L, withJitter.calculateDelayMillis(attempt = 0, randomUnit = { 1.0 }))
        // Jittered value never exceeds maxDelayMillis.
        assertEquals(5_000L, withJitter.calculateDelayMillis(attempt = 5, randomUnit = { 1.0 }))
    }

    @Test
    fun honorsRetryAfterHeaderAndCapsToMaxDelay() {
        val policy = RetryPolicy(
            initialDelayMillis = 500L,
            maxDelayMillis = 10_000L,
            jitterFactor = 0.0,
            respectRetryAfter = true
        )
        assertEquals(4_000L, policy.calculateDelayMillis(attempt = 0, retryAfterSeconds = 4L))
        assertEquals(10_000L, policy.calculateDelayMillis(attempt = 0, retryAfterSeconds = 60L))

        val ignoringHeader = policy.copy(respectRetryAfter = false)
        assertEquals(500L, ignoringHeader.calculateDelayMillis(attempt = 0, retryAfterSeconds = 4L))
    }

    @Test
    fun defaultStatusCodesAndNonePreset() {
        assertTrue(RetryPolicy.DEFAULT.isRetryableStatus(429))
        assertTrue(RetryPolicy.DEFAULT.isRetryableStatus(503))
        assertTrue(RetryPolicy.DEFAULT.isRetryableStatus(408))
        assertFalse(RetryPolicy.DEFAULT.isRetryableStatus(400))
        assertFalse(RetryPolicy.DEFAULT.isRetryableStatus(401))
        assertFalse(RetryPolicy.DEFAULT.isRetryableStatus(422))

        assertEquals(0, RetryPolicy.NONE.maxRetries)
        assertFalse(RetryPolicy.NONE.retryOnNetworkErrors)
        assertEquals(0L, RetryPolicy.NONE.calculateDelayMillis(0))
    }

    @Test
    fun executorRetries429UsingRetryAfterAndSucceeds() = runTest {
        val policy = RetryPolicy(
            maxRetries = 3,
            initialDelayMillis = 200L,
            maxDelayMillis = 10_000L,
            jitterFactor = 0.0
        )
        val recordedDelays = mutableListOf<Long>()
        var attempts = 0

        val result = executeWithRetry(policy, delayFn = { recordedDelays += it }) {
            attempts++
            if (attempts == 1) {
                throw TonApiException(statusCode = 429, message = "rate limit", retryAfterSeconds = 3L)
            }
            if (attempts == 2) {
                throw TonApiException(statusCode = 503, message = "upstream unavailable")
            }
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(3, attempts)
        // First retry honors Retry-After=3s; second retry uses backoff attempt=1 (200 * 2 = 400ms).
        assertEquals(listOf(3_000L, 400L), recordedDelays)
    }

    @Test
    fun executorDoesNotRetryClientErrorsOrCancellation() = runTest {
        val policy = RetryPolicy(maxRetries = 3, initialDelayMillis = 100L, jitterFactor = 0.0)
        var attempts = 0

        val err = assertFailsWith<TonApiException> {
            executeWithRetry(policy, delayFn = {}) {
                attempts++
                throw TonApiException(statusCode = 422, message = "bad boc")
            }
        }
        assertEquals(422, err.statusCode)
        assertEquals(1, attempts)

        var cancelAttempts = 0
        assertFailsWith<CancellationException> {
            executeWithRetry(policy, delayFn = {}) {
                cancelAttempts++
                throw CancellationException("caller stopped")
            }
        }
        assertEquals(1, cancelAttempts)
    }

    @Test
    fun executorRetriesTransientIoAndStopsAfterMaxRetries() = runTest {
        val policy = RetryPolicy(maxRetries = 2, initialDelayMillis = 100L, jitterFactor = 0.0)
        val delays = mutableListOf<Long>()
        var attempts = 0

        assertFailsWith<IOException> {
            executeWithRetry(policy, delayFn = { delays += it }) {
                attempts++
                throw IOException("connection reset")
            }
        }
        assertEquals(3, attempts) // initial try + 2 retries
        assertEquals(listOf(100L, 200L), delays)

        var noNetRetryAttempts = 0
        assertFailsWith<IOException> {
            executeWithRetry(policy.copy(retryOnNetworkErrors = false), delayFn = {}) {
                noNetRetryAttempts++
                throw IOException("connection reset")
            }
        }
        assertEquals(1, noNetRetryAttempts)
    }
}

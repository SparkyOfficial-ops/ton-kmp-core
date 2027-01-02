package ton.client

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
}

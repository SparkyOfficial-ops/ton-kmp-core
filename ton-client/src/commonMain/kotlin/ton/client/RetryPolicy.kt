package ton.client

import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Retry and backoff settings for HTTP 429 and transient transport/server errors.
 *
 * Pass [RetryPolicy.NONE] to disable retries, or [RetryPolicy.DEFAULT] for standard
 * exponential backoff that honors server `Retry-After` headers.
 */
data class RetryPolicy(
    val maxRetries: Int = 3,
    val initialDelayMillis: Long = 500L,
    val maxDelayMillis: Long = 10_000L,
    val backoffFactor: Double = 2.0,
    val jitterFactor: Double = 0.2,
    val respectRetryAfter: Boolean = true,
    val retryableStatusCodes: Set<Int> = DEFAULT_RETRYABLE_STATUS_CODES,
    val retryOnNetworkErrors: Boolean = true
) {
    init {
        require(maxRetries >= 0) { "maxRetries must be non-negative, got $maxRetries" }
        require(initialDelayMillis >= 0L) { "initialDelayMillis must be non-negative, got $initialDelayMillis" }
        require(maxDelayMillis >= initialDelayMillis) {
            "maxDelayMillis ($maxDelayMillis) must be >= initialDelayMillis ($initialDelayMillis)"
        }
        require(backoffFactor >= 1.0 && backoffFactor.isFinite()) {
            "backoffFactor must be finite and >= 1.0, got $backoffFactor"
        }
        require(jitterFactor in 0.0..1.0) {
            "jitterFactor must be in 0.0..1.0, got $jitterFactor"
        }
    }

    fun isRetryableStatus(statusCode: Int): Boolean = statusCode in retryableStatusCodes

    /**
     * Computes the wait duration before retry [attempt] (0-based: 0 is the first retry).
     *
     * When [respectRetryAfter] is enabled and [retryAfterSeconds] is present, that server-provided
     * delay is used (capped at [maxDelayMillis]). Otherwise exponential backoff with symmetric
     * jitter (`+/- jitterFactor`) is applied.
     */
    fun calculateDelayMillis(
        attempt: Int,
        retryAfterSeconds: Long? = null,
        randomUnit: () -> Double = { Random.nextDouble() }
    ): Long {
        require(attempt >= 0) { "attempt must be non-negative, got $attempt" }

        if (respectRetryAfter && retryAfterSeconds != null && retryAfterSeconds > 0L) {
            val serverDelayMs = if (retryAfterSeconds > Long.MAX_VALUE / 1_000L) {
                Long.MAX_VALUE
            } else {
                retryAfterSeconds * 1_000L
            }
            return min(serverDelayMs, maxDelayMillis)
        }

        if (initialDelayMillis == 0L) return 0L

        val raw = initialDelayMillis.toDouble() * backoffFactor.pow(attempt.toDouble())
        val capped = min(raw, maxDelayMillis.toDouble())
        if (jitterFactor == 0.0) {
            return capped.roundToLong().coerceIn(0L, maxDelayMillis)
        }

        val unit = randomUnit().coerceIn(0.0, 1.0)
        val jitterMultiplier = 1.0 + ((unit * 2.0 - 1.0) * jitterFactor)
        return (capped * jitterMultiplier).roundToLong().coerceIn(0L, maxDelayMillis)
    }

    companion object {
        val DEFAULT_RETRYABLE_STATUS_CODES: Set<Int> = setOf(408, 429, 500, 502, 503, 504)

        val NONE: RetryPolicy = RetryPolicy(
            maxRetries = 0,
            initialDelayMillis = 0L,
            maxDelayMillis = 0L,
            jitterFactor = 0.0,
            retryOnNetworkErrors = false
        )

        val DEFAULT: RetryPolicy = RetryPolicy()
    }
}

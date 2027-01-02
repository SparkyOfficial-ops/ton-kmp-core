package ton.client

import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.io.IOException

internal suspend fun <T> executeWithRetry(
    policy: RetryPolicy,
    delayFn: suspend (Long) -> Unit = { delay(it) },
    block: suspend () -> T
): T {
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: TonApiException) {
            if (attempt >= policy.maxRetries || !policy.isRetryableStatus(e.statusCode)) {
                throw e
            }
            val waitMs = policy.calculateDelayMillis(
                attempt = attempt,
                retryAfterSeconds = e.retryAfterSeconds
            )
            attempt++
            if (waitMs > 0L) {
                delayFn(waitMs)
            }
        } catch (e: Throwable) {
            if (attempt >= policy.maxRetries || !policy.retryOnNetworkErrors || !isTransientNetworkError(e)) {
                throw e
            }
            val waitMs = policy.calculateDelayMillis(attempt = attempt)
            attempt++
            if (waitMs > 0L) {
                delayFn(waitMs)
            }
        }
    }
}

internal fun isTransientNetworkError(error: Throwable): Boolean {
    return error is IOException || error is HttpRequestTimeoutException
}

internal fun parseRetryAfterSeconds(response: HttpResponse): Long? {
    val header = response.headers[HttpHeaders.RetryAfter]?.trim() ?: return null
    val seconds = header.toLongOrNull() ?: return null
    return maxOf(1L, seconds)
}

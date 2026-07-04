package com.groovecast.sdk.network.interceptors

import com.groovecast.sdk.internal.utils.SdkLogger
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

// ONLY retries IOException (connectivity-level failures).
// Does NOT retry HTTP 4xx or 5xx — those are handled by NetworkBatchSender
// via the offline Room queue because they need session-aware back-off logic.
//
// OkHttp interceptors run on OkHttp's own IO thread pool, not on a coroutine.
// Thread.sleep() is therefore correct here — there is no coroutine dispatcher
// to suspend on and no main-thread risk.
internal class RetryInterceptor(private val maxRetries: Int = MAX_RETRIES) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var lastException: IOException? = null

        repeat(maxRetries + 1) { attempt ->
            try {
                if (attempt > 0) {
                    val delayMs = BACKOFF_BASE_MS * attempt   // 1 s, 2 s
                    SdkLogger.d(TAG, "Retry #$attempt for ${request.url} — waiting ${delayMs}ms")
                    Thread.sleep(delayMs)
                }
                return chain.proceed(request)
            } catch (e: IOException) {
                lastException = e
                SdkLogger.d(TAG, "IOException on attempt $attempt: ${e.message}")
            }
        }

        throw lastException ?: IOException("Request failed after $maxRetries retries")
    }

    private companion object {
        const val TAG             = "RetryInterceptor"
        const val MAX_RETRIES     = 2
        const val BACKOFF_BASE_MS = 1_000L
    }
}

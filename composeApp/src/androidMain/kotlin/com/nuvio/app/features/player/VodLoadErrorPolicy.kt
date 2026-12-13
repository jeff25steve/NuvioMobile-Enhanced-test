package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy

/**
 * Bounded retries for transient VOD HTTP failures.
 *
 * The default policy remains authoritative for fallback selection and non-HTTP errors.
 * Permanent client errors are not retried. Retryable server/rate-limit responses receive
 * a bounded exponential backoff so short provider/CDN incidents can recover without
 * keeping a broken stream in an indefinite retry loop.
 */
internal object VodLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    private const val MAX_HTTP_RETRIES = 7
    private const val INITIAL_HTTP_RETRY_DELAY_MS = 1_000L
    private const val MAX_HTTP_RETRY_DELAY_MS = 60_000L

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val statusCode = loadErrorInfo.exception.httpResponseCode() ?: return super.getRetryDelayMsFor(loadErrorInfo)

        if (statusCode in PERMANENT_CLIENT_ERROR_CODES) return C.TIME_UNSET
        if (statusCode !in RETRYABLE_HTTP_ERROR_CODES) return super.getRetryDelayMsFor(loadErrorInfo)
        if (loadErrorInfo.errorCount > MAX_HTTP_RETRIES) return C.TIME_UNSET

        val exponent = (loadErrorInfo.errorCount - 1).coerceAtLeast(0).coerceAtMost(6)
        val multiplier = 1L shl exponent
        return (INITIAL_HTTP_RETRY_DELAY_MS * multiplier).coerceAtMost(MAX_HTTP_RETRY_DELAY_MS)
    }

    private fun Throwable.httpResponseCode(): Int? =
        generateSequence(this) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode

    private val PERMANENT_CLIENT_ERROR_CODES = setOf(
        400, // Bad request
        401, // Expired/invalid credentials
        403, // Forbidden
        404, // Removed resource
        405, // Unsupported method
        410, // Gone/expired source
        422, // Unprocessable source
    )

    private val RETRYABLE_HTTP_ERROR_CODES = setOf(408, 425, 429) + (500..599)
}

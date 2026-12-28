package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Bounded retries for transient VOD HTTP failures.
 *
 * The default policy remains authoritative for fallback selection and non-HTTP errors.
 * Permanent client errors are not retried. Retryable server/rate-limit responses receive
 * a short bounded exponential backoff. 429/503 Retry-After instructions are respected
 * when they fit the retry budget, avoiding premature retries against a throttling server.
 */
internal object VodLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    private const val MAX_HTTP_RETRIES = 5
    private const val INITIAL_HTTP_RETRY_DELAY_MS = 1_000L
    private const val MAX_HTTP_RETRY_DELAY_MS = 16_000L
    private const val MAX_RETRY_AFTER_DELAY_MS = 30_000L

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (dataType == C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE) {
            super.getMinimumLoadableRetryCount(dataType)
        } else {
            MAX_HTTP_RETRIES
        }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val failedResponse = loadErrorInfo.exception.httpResponseError()
            ?: return super.getRetryDelayMsFor(loadErrorInfo)
        val statusCode = failedResponse.responseCode
        if (statusCode == 416) return super.getRetryDelayMsFor(loadErrorInfo)

        val retryAfter = if (statusCode in RETRY_AFTER_STATUS_CODES) {
            // The exception retains the actual failed HTTP response. Load-event headers
            // may be unavailable or altered by a wrapping data source (for example, our
            // response-header overrides). Respect the actual server before that fallback.
            failedResponse.headerFields.retryAfterDelayMs()
                ?: loadErrorInfo.loadEventInfo.responseHeaders.retryAfterDelayMs()
        } else {
            null
        }
        val retryable = statusCode in TRANSIENT_CLIENT_ERROR_CODES ||
            statusCode in 500..599 ||
            (statusCode == 413 && retryAfter != null)
        if (statusCode in 400..499 && !retryable) return C.TIME_UNSET
        if (!retryable) return super.getRetryDelayMsFor(loadErrorInfo)
        if (loadErrorInfo.errorCount > MAX_HTTP_RETRIES) return C.TIME_UNSET

        val exponent = (loadErrorInfo.errorCount - 1).coerceAtLeast(0).coerceAtMost(MAX_HTTP_RETRIES - 1)
        val backoff = (INITIAL_HTTP_RETRY_DELAY_MS * (1L shl exponent))
            .coerceAtMost(MAX_HTTP_RETRY_DELAY_MS)
        if (retryAfter != null) {
            if (retryAfter > MAX_RETRY_AFTER_DELAY_MS) return C.TIME_UNSET
            return maxOf(backoff, retryAfter)
        }
        return backoff
    }

    private fun Map<String, List<String>>.retryAfterDelayMs(): Long? {
        val value = entries.firstOrNull { (name, _) ->
            name.equals("Retry-After", ignoreCase = true)
        }?.value?.firstOrNull()?.trim()?.takeIf(String::isNotEmpty) ?: return null

        val delaySeconds = value.toLongOrNull()
        if (delaySeconds != null) {
            if (delaySeconds < 0L) return null
            return if (delaySeconds > MAX_RETRY_AFTER_DELAY_MS / 1_000L) {
                MAX_RETRY_AFTER_DELAY_MS + 1L
            } else {
                delaySeconds * 1_000L
            }
        }

        val parser = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("GMT")
        }
        val position = ParsePosition(0)
        val date = parser.parse(value, position) ?: return null
        if (position.index != value.length) return null
        return (date.time - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    private fun Throwable.httpResponseError(): HttpDataSource.InvalidResponseCodeException? =
        generateSequence(this) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()

    private val TRANSIENT_CLIENT_ERROR_CODES = setOf(408, 425, 429)
    private val RETRY_AFTER_STATUS_CODES = setOf(413, 429, 503)
}

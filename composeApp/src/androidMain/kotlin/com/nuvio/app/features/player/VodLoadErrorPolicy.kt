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
        val statusCode = loadErrorInfo.exception.httpResponseCode()
            ?: return super.getRetryDelayMsFor(loadErrorInfo)
        if (statusCode in PERMANENT_CLIENT_ERROR_CODES) return C.TIME_UNSET
        if (statusCode !in RETRYABLE_HTTP_ERROR_CODES) return super.getRetryDelayMsFor(loadErrorInfo)
        if (loadErrorInfo.errorCount > MAX_HTTP_RETRIES) return C.TIME_UNSET

        val exponent = (loadErrorInfo.errorCount - 1).coerceAtLeast(0).coerceAtMost(MAX_HTTP_RETRIES - 1)
        val backoff = (INITIAL_HTTP_RETRY_DELAY_MS * (1L shl exponent))
            .coerceAtMost(MAX_HTTP_RETRY_DELAY_MS)
        if (statusCode == 429 || statusCode == 503) {
            val retryAfter = loadErrorInfo.loadEventInfo.responseHeaders.retryAfterDelayMs()
            if (retryAfter != null) {
                if (retryAfter > MAX_RETRY_AFTER_DELAY_MS) return C.TIME_UNSET
                return maxOf(backoff, retryAfter)
            }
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

    private fun Throwable.httpResponseCode(): Int? =
        generateSequence(this) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode

    private val PERMANENT_CLIENT_ERROR_CODES = setOf(400, 401, 403, 404, 405, 410, 422)
    private val RETRYABLE_HTTP_ERROR_CODES = setOf(408, 425, 429) + (500..599)
}

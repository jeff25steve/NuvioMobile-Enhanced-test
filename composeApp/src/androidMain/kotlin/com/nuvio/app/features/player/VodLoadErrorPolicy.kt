package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import java.io.FileNotFoundException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone

/**
 * Bounded retries for transient VOD HTTP failures.
 *
 * Fallback selection remains inherited. Ordinary retry-delay decisions retain the pinned
 * Media3 defaults over one bounded observation of the exception chain.
 * Permanent client errors are not retried. Retryable server/rate-limit responses receive
 * a short bounded exponential backoff. 429/503 Retry-After instructions are respected
 * when they fit the retry budget, avoiding premature retries against a throttling server.
 */
internal object VodLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    private const val MAX_HTTP_RETRIES = 5
    private const val INITIAL_HTTP_RETRY_DELAY_MS = 1_000L
    private const val MAX_HTTP_RETRY_DELAY_MS = 16_000L
    private const val MAX_RETRY_AFTER_DELAY_MS = 30_000L
    private const val MAX_ERROR_CAUSE_DEPTH = 128

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (dataType == C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE) {
            super.getMinimumLoadableRetryCount(dataType)
        } else {
            MAX_HTTP_RETRIES
        }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        // Observe causes once: a cause getter can change on a second traversal.
        // Never hand the original chain to the unbounded default retry-delay scan.
        val chain = loadErrorInfo.exception.scanHttpResponseError()
        if (!chain.complete) return C.TIME_UNSET
        val failedResponse = chain.response ?: return chain.defaultRetryDelayMs(loadErrorInfo.errorCount)
        val statusCode = failedResponse.responseCode
        if (statusCode == 416) return chain.defaultRetryDelayMs(loadErrorInfo.errorCount)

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
        if (!retryable) return chain.defaultRetryDelayMs(loadErrorInfo.errorCount)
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

        // RFC decimal delay-seconds can exceed Long even though the value is
        // syntactically valid. Saturate at our wait budget instead of treating
        // a very long server delay as absent and retrying prematurely.
        decimalRetryAfterDelayMs(value)?.let { return it }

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

    private fun decimalRetryAfterDelayMs(value: String): Long? {
        val maximumSeconds = MAX_RETRY_AFTER_DELAY_MS / 1_000L
        var seconds = 0L
        if (value.isEmpty()) return null
        for (character in value) {
            if (character !in '0'..'9') return null
            // Keep checking grammar after the budget is exceeded, but do not
            // accumulate large integers or mistake a malformed suffix for a
            // confirmed server instruction.
            if (seconds <= maximumSeconds) seconds = seconds * 10L + (character - '0')
        }
        return if (seconds > maximumSeconds) MAX_RETRY_AFTER_DELAY_MS + 1L else seconds * 1_000L
    }

    private data class HttpCauseScan(
        val response: HttpDataSource.InvalidResponseCodeException?,
        val complete: Boolean,
        val defaultNonRetriable: Boolean,
    ) {
        // Preserve the pinned Media3 1.11.1 default arithmetic, including its
        // integer types. The host parity fixture detects default-policy drift.
        fun defaultRetryDelayMs(errorCount: Int): Long =
            if (defaultNonRetriable) C.TIME_UNSET else minOf((errorCount - 1) * 1_000, 5_000).toLong()
    }

    private fun Throwable.blocksDefaultRetry(): Boolean =
        this is ParserException ||
            this is FileNotFoundException ||
            this is HttpDataSource.CleartextNotPermittedException ||
            this is Loader.UnexpectedLoaderException ||
            (this is DataSourceException && reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)

    private fun Throwable.scanHttpResponseError(): HttpCauseScan {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = this
        var response: HttpDataSource.InvalidResponseCodeException? = null
        var defaultNonRetriable = false
        repeat(MAX_ERROR_CAUSE_DEPTH) {
            val cause = current ?: return HttpCauseScan(response, true, defaultNonRetriable)
            if (!visited.add(cause)) return HttpCauseScan(response, false, defaultNonRetriable)
            if (response == null && cause is HttpDataSource.InvalidResponseCodeException) response = cause
            defaultNonRetriable = defaultNonRetriable || cause.blocksDefaultRetry()
            current = cause.cause
        }
        return HttpCauseScan(response, current == null, defaultNonRetriable)
    }

    private val TRANSIENT_CLIENT_ERROR_CODES = setOf(408, 425, 429)
    private val RETRY_AFTER_STATUS_CODES = setOf(413, 429, 503)
}

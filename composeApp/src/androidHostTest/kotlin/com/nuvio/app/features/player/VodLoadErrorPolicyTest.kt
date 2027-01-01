package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VodLoadErrorPolicyTest {
    private val policy = VodLoadErrorPolicy

    @Test
    fun appliesTheVODRetryBudgetWithoutChangingProgressiveLiveDefaults() {
        assertEquals(5, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
        assertEquals(
            6,
            policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE),
        )
    }

    @Test
    fun retriesRateLimitWithBoundedIncreasingBackoff() {
        assertEquals(1_000L, policy.getRetryDelayMsFor(loadInfo(429, 1)))
        assertEquals(2_000L, policy.getRetryDelayMsFor(loadInfo(429, 2)))
        assertEquals(4_000L, policy.getRetryDelayMsFor(loadInfo(429, 3)))
        assertEquals(8_000L, policy.getRetryDelayMsFor(loadInfo(429, 4)))
        assertEquals(16_000L, policy.getRetryDelayMsFor(loadInfo(429, 5)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(429, 6)))
    }

    @Test
    fun stopsRetryingPermanentHttpClientErrorsImmediately() {
        for (status in listOf(400, 401, 403, 404, 405, 409, 410, 415, 422, 451)) {
            assertEquals(
                C.TIME_UNSET,
                policy.getRetryDelayMsFor(loadInfo(status, 1)),
                "HTTP $status must not be blindly retried",
            )
        }
    }

    @Test
    fun transientGatewayErrorsUseBoundedBackoffAndStopAfterBudget() {
        assertEquals(1_000L, policy.getRetryDelayMsFor(loadInfo(503, 1)))
        assertEquals(8_000L, policy.getRetryDelayMsFor(loadInfo(502, 4)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(503, 8)))
    }

    @Test
    fun retriesPayloadTooLargeOnlyWhenServerProvidesRetryAfter() {
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(413, 1)))
        assertEquals(
            10_000L,
            policy.getRetryDelayMsFor(loadInfo(413, 1, mapOf("Retry-After" to listOf("10")))),
        )
    }

    @Test
    fun honorsRetryAfterSecondsForRateLimitsAndServiceUnavailable() {
        assertEquals(10_000L, policy.getRetryDelayMsFor(loadInfo(429, 1, mapOf("retry-after" to listOf("10")))))
        assertEquals(20_000L, policy.getRetryDelayMsFor(loadInfo(503, 1, mapOf("Retry-After" to listOf("20")))))
    }

    @Test
    fun honorsHttpDateRetryAfterAndFallsBackForInvalidHeaders() {
        val formatter = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
        }
        // Leave enough headroom for slow CI scheduling: HTTP-date values have
        // whole-second precision, and the parser compares against the live clock.
        val retryAt = formatter.format(Date(System.currentTimeMillis() + 25_000L))
        val dateDelay = policy.getRetryDelayMsFor(loadInfo(429, 1, mapOf("Retry-After" to listOf(retryAt))))
        assertTrue(
            dateDelay in 2_000L..25_000L,
            "Expected the parsed HTTP-date to override the 1s fallback; actual delay was $dateDelay ms",
        )

        assertEquals(1_000L, policy.getRetryDelayMsFor(loadInfo(429, 1, mapOf("Retry-After" to listOf("not-a-date")))))
    }

    @Test
    fun refusesRetryAfterBeyondTheBoundedWaitBudget() {
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(429, 1, mapOf("Retry-After" to listOf("31")))))
    }

    @Test
    fun honorsHeadersRetainedByFailedHttpOpenWhenLoadEventHasNone() {
        assertEquals(10_000L, policy.getRetryDelayMsFor(loadInfo(
            429, 1, exceptionHeaders = mapOf("Retry-After" to listOf("10")),
        )))
        assertEquals(20_000L, policy.getRetryDelayMsFor(loadInfo(
            503, 1, exceptionHeaders = mapOf("retry-after" to listOf("20")),
        )))
        assertEquals(10_000L, policy.getRetryDelayMsFor(loadInfo(
            413, 1, exceptionHeaders = mapOf("Retry-After" to listOf("10")),
        )))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(
            429, 1, exceptionHeaders = mapOf("Retry-After" to listOf("31")),
        )))
    }

    @Test
    fun failedResponseHeadersTakePrecedenceOverEventHeaders() {
        val actualHeaders = mapOf("Retry-After" to listOf("31"))
        val overriddenHeaders = mergePlaybackResponseHeaders(actualHeaders, mapOf("retry-after" to "2"))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(
            503, 1,
            responseHeaders = overriddenHeaders,
            exceptionHeaders = actualHeaders,
        )))
        assertEquals(10_000L, policy.getRetryDelayMsFor(loadInfo(
            429, 1,
            responseHeaders = mapOf("Retry-After" to listOf("31")),
            exceptionHeaders = mapOf("Retry-After" to listOf("10")),
        )))
    }

    @Test
    fun unusableFailedResponseHeaderRetainsEventHeaderFallback() {
        assertEquals(10_000L, policy.getRetryDelayMsFor(loadInfo(
            429, 1,
            responseHeaders = mapOf("Retry-After" to listOf("10")),
            exceptionHeaders = mapOf("Retry-After" to listOf("invalid")),
        )))
    }

    @Test
    fun rangeErrorsKeepMedia3DefaultRecoveryBehavior() {
        assertEquals(0L, policy.getRetryDelayMsFor(loadInfo(416, 1)))
    }

    @Test
    fun nonHttpErrorsKeepMedia3DefaultRetryBehavior() {
        val uri = Uri.parse("https://cdn.example/video.m3u8")
        val error = LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(
                1L,
                DataSpec(uri),
                uri,
                emptyMap(),
                1L,
                1L,
                0L,
            ),
            MediaLoadData(0, 0, null, 0, null, 0L, 0L),
            IOException("connection reset"),
            1,
        )
        assertEquals(0L, policy.getRetryDelayMsFor(error))
    }


    @Test
    fun unrepresentableRetryAfterSecondsRemainBeyondBudgetAndCannotUseEventFallback() {
        for (status in listOf(413, 429, 503)) {
            for (value in listOf("9223372036854775808", "9".repeat(256), "0".repeat(64) + "31")) {
                assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(
                    status, 1,
                    responseHeaders = mapOf("Retry-After" to listOf("1")),
                    exceptionHeaders = mapOf("Retry-After" to listOf(value)),
                )), "HTTP $status oversized decimal must not retry early")
            }
        }
        assertEquals(20_000L, policy.getRetryDelayMsFor(loadInfo(
            429, 1, exceptionHeaders = mapOf("Retry-After" to listOf("0".repeat(64) + "20")),
        )))
        // A nondecimal suffix is malformed, not proof of an overbudget server delay.
        assertEquals(10_000L, policy.getRetryDelayMsFor(loadInfo(
            503, 1, responseHeaders = mapOf("Retry-After" to listOf("10")),
            exceptionHeaders = mapOf("Retry-After" to listOf("9".repeat(256) + "x")),
        )))
    }

    @Test
    fun cyclicCauseGraphCannotHangRetryOrFallThroughToUnboundedDefaultTraversal() {
        // Counted getters model a real cyclic cause graph while keeping the RED
        // run finite even if the old code ignores thread interruption.
        val first = CountedCauseIOException()
        val second = CountedCauseIOException()
        first.next = second
        second.next = first
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(errorInfo(first)))
        assertTrue(first.reads <= 2 && second.reads <= 2, "Duplicate cause traversal")
    }

    @Test
    fun excessiveCauseDepthDoesNotReachDefaultTraversalButOrdinaryNestedHttpStillWorks() {
        var deepest = IOException("synthetic root")
        repeat(127) { deepest = IOException("synthetic wrapper", deepest) }
        assertEquals(0L, policy.getRetryDelayMsFor(errorInfo(deepest)))
        deepest = IOException("synthetic wrapper", deepest)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(errorInfo(deepest)))

        val nestedHttp = IOException("synthetic wrapper", loadInfo(503, 1).exception)
        assertEquals(1_000L, policy.getRetryDelayMsFor(errorInfo(nestedHttp)))
        val nestedOrdinary = IOException("synthetic wrapper", IOException("synthetic root"))
        assertEquals(0L, policy.getRetryDelayMsFor(errorInfo(nestedOrdinary)))
        val nestedPermanent = IOException("synthetic wrapper", FileNotFoundException("synthetic missing"))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(errorInfo(nestedPermanent)))
    }


    @Test
    fun changingCauseGetterIsObservedOnceBeforeDefaultRetryDecision() {
        val changing = object : IOException("synthetic changing cause") {
            var reads = 0
            override val cause: Throwable?
                get() {
                    reads++
                    check(reads <= 256) { "A second traversal followed a changed cycle" }
                    return if (reads == 1) null else this
                }
        }
        assertEquals(0L, policy.getRetryDelayMsFor(errorInfo(changing)))
        assertEquals(1, changing.reads)
    }

    @Test
    fun observedDefaultFallbackMatchesPinnedMedia3ForStableOrdinaryAndPermanentCauses() {
        val default = DefaultLoadErrorHandlingPolicy()
        val spec = DataSpec(Uri.parse("https://cdn.example/video.m3u8"))
        val causes = listOf(
            IOException("ordinary"),
            FileNotFoundException("synthetic missing"),
            ParserException.createForMalformedContainer("synthetic malformed", null),
            HttpDataSource.CleartextNotPermittedException(IOException("synthetic cleartext"), spec),
            Loader.UnexpectedLoaderException(IllegalStateException("synthetic loader failure")),
            DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
            DataSourceException(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED),
            loadInfo(416, 1).exception,
            loadInfo(300, 1).exception,
            ParserException.createForMalformedContainer("synthetic range wrapper", loadInfo(416, 1).exception),
        )
        for (cause in causes) {
            for (error in listOf(cause, IOException("synthetic wrapper", cause))) {
                for (errorCount in listOf(0, 1, 2, 6, Int.MAX_VALUE)) {
                    val info = errorInfo(error, errorCount)
                    assertEquals(
                        default.getRetryDelayMsFor(info),
                        policy.getRetryDelayMsFor(info),
                        "Default fallback drift for ${cause.javaClass.simpleName}, count=$errorCount",
                    )
                }
            }
        }

        // Preserve the existing custom transient HTTP decision even when a
        // normally permanent outer class wraps a retryable HTTP cause.
        val transient = ParserException.createForMalformedContainer("synthetic wrapper", loadInfo(503, 1).exception)
        assertEquals(1_000L, policy.getRetryDelayMsFor(errorInfo(transient)))
    }

    private class CountedCauseIOException : IOException("synthetic cyclic cause") {
        lateinit var next: Throwable
        var reads = 0
            private set
        override val cause: Throwable?
            get() {
                reads++
                check(reads <= 256) { "Retry policy did not bound cyclic cause traversal" }
                return next
            }
    }

    private fun errorInfo(error: IOException, errorCount: Int = 1): LoadErrorHandlingPolicy.LoadErrorInfo {
        val uri = Uri.parse("https://cdn.example/video.m3u8")
        return LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(1L, DataSpec(uri), uri, emptyMap(), 1L, 1L, 0L),
            MediaLoadData(0, 0, null, 0, null, 0L, 0L),
            error,
            errorCount,
        )
    }

    private fun loadInfo(
        status: Int,
        errorCount: Int,
        responseHeaders: Map<String, List<String>> = emptyMap(),
        exceptionHeaders: Map<String, List<String>> = emptyMap(),
    ): LoadErrorHandlingPolicy.LoadErrorInfo {
        val uri = Uri.parse("https://cdn.example/video.m3u8")
        val exception = HttpDataSource.InvalidResponseCodeException(
            status,
            "HTTP $status",
            null,
            exceptionHeaders,
            DataSpec(uri),
            ByteArray(0),
        )
        return LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(
                1L,
                DataSpec(uri),
                uri,
                responseHeaders,
                1L,
                1L,
                0L,
            ),
            MediaLoadData(0, 0, null, 0, null, 0L, 0L),
            exception,
            errorCount,
        )
    }
}

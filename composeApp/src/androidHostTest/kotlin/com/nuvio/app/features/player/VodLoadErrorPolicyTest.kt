package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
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

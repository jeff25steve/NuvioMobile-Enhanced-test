package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VodLoadErrorPolicyTest {
    private val policy = VodLoadErrorPolicy

    @Test
    fun retriesRateLimitWithBoundedIncreasingBackoff() {
        assertEquals(1_000L, policy.getRetryDelayMsFor(loadInfo(429, 1)))
        assertEquals(2_000L, policy.getRetryDelayMsFor(loadInfo(429, 2)))
        assertEquals(4_000L, policy.getRetryDelayMsFor(loadInfo(429, 3)))
        assertEquals(8_000L, policy.getRetryDelayMsFor(loadInfo(429, 4)))
        assertEquals(16_000L, policy.getRetryDelayMsFor(loadInfo(429, 5)))
        assertEquals(32_000L, policy.getRetryDelayMsFor(loadInfo(429, 6)))
        assertEquals(60_000L, policy.getRetryDelayMsFor(loadInfo(429, 7)))
        assertEquals(60_000L, policy.getRetryDelayMsFor(loadInfo(429, 8)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadInfo(429, 9)))
    }

    @Test
    fun stopsRetryingPermanentHttpClientErrorsImmediately() {
        for (status in listOf(400, 401, 403, 404, 405, 410, 422)) {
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
    fun rangeErrorsKeepMedia3DefaultRecoveryBehavior() {
        assertEquals(0L, policy.getRetryDelayMsFor(loadInfo(416, 1)))
    }

    @Test
    fun nonHttpErrorsKeepMedia3DefaultRetryBehavior() {
        val uri = Uri.parse("https://cdn.example/video.m3u8")
        val error = LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(
                taskId = 1L,
                dataSpec = DataSpec(uri),
                uri = uri,
                responseHeaders = emptyMap(),
                elapsedRealtimeMs = 1L,
                loadDurationMs = 1L,
                bytesLoaded = 0L,
            ),
            MediaLoadData(0, 0, null, 0, null, 0L, 0L),
            IOException("connection reset"),
            1,
        )
        assertEquals(0L, policy.getRetryDelayMsFor(error))
    }

    private fun loadInfo(status: Int, errorCount: Int): LoadErrorHandlingPolicy.LoadErrorInfo {
        val uri = Uri.parse("https://cdn.example/video.m3u8")
        val exception = HttpDataSource.InvalidResponseCodeException(
            status,
            "HTTP $status",
            null,
            emptyMap(),
            DataSpec(uri),
            ByteArray(0),
        )
        return LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(
                taskId = 1L,
                dataSpec = DataSpec(uri),
                uri = uri,
                responseHeaders = emptyMap(),
                elapsedRealtimeMs = 1L,
                loadDurationMs = 1L,
                bytesLoaded = 0L,
            ),
            MediaLoadData(0, 0, null, 0, null, 0L, 0L),
            exception,
            errorCount,
        )
    }
}

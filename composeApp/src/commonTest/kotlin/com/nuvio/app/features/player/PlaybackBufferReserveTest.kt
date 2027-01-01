package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlaybackBufferReserveTest {
    private fun reserve(
        positionMs: Long = 120_000L,
        bufferedPositionMs: Long = 145_500L,
        durationMs: Long = 7_200_000L,
        playbackSpeed: Float = 1f,
        sourceCurrent: Boolean = true,
        isLive: Boolean = false,
        isOpening: Boolean = false,
        isEnded: Boolean = false,
        isCasting: Boolean = false,
    ): PlaybackBufferReserve? = playbackBufferReserve(
        positionMs = positionMs,
        bufferedPositionMs = bufferedPositionMs,
        durationMs = durationMs,
        playbackSpeed = playbackSpeed,
        sourceCurrent = sourceCurrent,
        isLive = isLive,
        isOpening = isOpening,
        isEnded = isEnded,
        isCasting = isCasting,
    )

    @Test
    fun reportedMediaReserveAndAdjustedWallTimeUseActualPlaybackSpeed() {
        val normal = assertNotNull(reserve())
        assertEquals(25_500L, normal.mediaAheadMs)
        assertNull(normal.wallAheadMs)
        assertNull(normal.playbackSpeed)

        val fast = assertNotNull(reserve(playbackSpeed = 2f))
        assertEquals(25_500L, fast.mediaAheadMs)
        assertEquals(12_750L, fast.wallAheadMs)
        assertEquals(2f, fast.playbackSpeed)

        val slow = assertNotNull(reserve(playbackSpeed = 0.5f))
        assertEquals(51_000L, slow.wallAheadMs)
        assertEquals(0.5f, slow.playbackSpeed)
    }

    @Test
    fun reserveIsClampedToRemainingMediaAndDoesNotInventBufferBehindPosition() {
        assertEquals(10_000L, assertNotNull(reserve(
            positionMs = 90_000L,
            bufferedPositionMs = 150_000L,
            durationMs = 100_000L,
        )).mediaAheadMs)
        assertEquals(0L, assertNotNull(reserve(
            positionMs = 90_000L,
            bufferedPositionMs = 90_000L,
            durationMs = 100_000L,
        )).mediaAheadMs)
        assertNull(reserve(bufferedPositionMs = 119_999L))
        assertNull(reserve(positionMs = -1L))
        assertNull(reserve(positionMs = 100_001L, durationMs = 100_000L))
        assertNull(reserve(durationMs = 0L))
    }

    @Test
    fun unknownLiveOpeningEndedCastAndStaleSourcesHaveNoLocalReserve() {
        assertNull(reserve(sourceCurrent = false))
        assertNull(reserve(isLive = true))
        assertNull(reserve(isOpening = true))
        assertNull(reserve(isEnded = true))
        assertNull(reserve(isCasting = true))
    }

    @Test
    fun invalidSpeedKeepsReportedMediaButNeverInventsAdjustedEstimate() {
        for (speed in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.MIN_VALUE)) {
            val result = assertNotNull(reserve(playbackSpeed = speed))
            assertEquals(25_500L, result.mediaAheadMs)
            assertNull(result.wallAheadMs)
            assertNull(result.playbackSpeed)
        }
    }

    @Test
    fun extremeMediaValuesRemainBoundedWithoutOverflowOrFalseWallEstimate() {
        val result = assertNotNull(reserve(
            positionMs = 1L,
            bufferedPositionMs = Long.MAX_VALUE,
            durationMs = Long.MAX_VALUE,
            playbackSpeed = 0.5f,
        ))
        assertEquals(Long.MAX_VALUE - 1L, result.mediaAheadMs)
        assertNull(result.wallAheadMs)
        assertNull(result.playbackSpeed)
    }
}

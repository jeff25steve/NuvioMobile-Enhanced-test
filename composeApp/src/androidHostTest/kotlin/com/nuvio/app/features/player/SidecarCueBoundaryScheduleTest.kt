package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.extractor.text.CuesWithTiming
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SidecarCueBoundaryScheduleTest {
    @Test
    fun shortCueAtDoubleSpeedIsNotBetweenFixedPolls() {
        val cue = CuesWithTiming(emptyList(), 150_000L, 20_000L)
        val cues = listOf(cue)
        fun seen(delayFor: (Long, Long?, Long?) -> Long): Boolean {
            val active = ArrayList<CuesWithTiming>()
            var nextIndex = 0
            var wallMs = 0L
            var saw = false
            while (wallMs < 250L) {
                val positionUs = wallMs * 2_000L
                nextIndex = advanceSortedSidecarEntries(cues, active, nextIndex, positionUs)
                saw = saw || active.contains(cue)
                val nextStart = cues.getOrNull(nextIndex)?.startTimeUs
                val nextEnd = active.minOfOrNull { it.endTimeUs }
                wallMs += delayFor(positionUs, nextStart, nextEnd)
            }
            return saw
        }
        assertFalse(seen { _, _, _ -> 100L })
        assertTrue(seen { pos, start, end ->
            sidecarCuePollDelayMs(pos, 2f, true, true, start, end)
        })
    }

    @Test
    fun earliestOverlapBoundaryUsesAdjustedSubtitlePositionAndSpeed() {
        // The current position already includes audio/subtitle offsets before scheduling.
        val adjustedPositionUs = 200_000L + 30_000L - 10_000L
        assertEquals(20L, sidecarCuePollDelayMs(adjustedPositionUs, 2f, true, true, 280_000L, 260_000L))
        assertEquals(30L, sidecarCuePollDelayMs(adjustedPositionUs, 2f, true, true, 280_000L, Long.MAX_VALUE))
        assertEquals(30L, sidecarCuePollDelayMs(adjustedPositionUs, 2f, true, true, 280_000L, C.TIME_UNSET))
    }

    @Test
    fun unknownDurationAndPastBoundaryDoNotCauseRepeatedImmediatePolling() {
        assertEquals(100L, sidecarCuePollDelayMs(50_000L, 1f, true, true, 50_000L, Long.MAX_VALUE))
        assertEquals(100L, sidecarCuePollDelayMs(50_000L, 1f, true, true, C.TIME_UNSET, null))
        assertEquals(100L, sidecarCuePollDelayMs(50_000L, 1f, true, true, null, null))
    }

    @Test
    fun pauseStaleGenerationInvalidSpeedAndUnsortedFallbackKeepExistingCadence() {
        assertEquals(100L, sidecarCuePollDelayMs(0, 2f, false, true, 20_000L, null))
        assertEquals(100L, sidecarCuePollDelayMs(0, 2f, true, false, 20_000L, null))
        for (speed in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(100L, sidecarCuePollDelayMs(0, speed, true, true, 20_000L, null))
        }
    }

    @Test
    fun intervalIsBoundedAndFractionalWallTimeRoundsUp() {
        assertEquals(10L, sidecarCuePollDelayMs(0, 3f, true, true, 1L, null))
        assertEquals(17L, sidecarCuePollDelayMs(0, 3f, true, true, 50_000L, null))
        assertEquals(100L, sidecarCuePollDelayMs(0, 1f, true, true, 900_000L, null))
    }
}

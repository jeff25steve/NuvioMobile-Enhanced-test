package com.nuvio.app.features.player.aiostreams

import androidx.media3.common.C
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssFrameTimelineTest {
    private fun assertFrame(clock: AssFrameTimeline, expectedTimeUs: Long, expectedReleaseNs: Long) {
        val frame = clock.snapshot()
        assertTrue(frame.hasFrame)
        assertEquals(expectedTimeUs, frame.scriptTimeUs)
        assertEquals(expectedReleaseNs, frame.releaseTimeNs)
    }

    @Test
    fun pausedFrameIsImmediatelyReprojectedForPositiveAndNegativeDelay() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        assertTrue(clock.publish(owner, 5_000_000L, 400L, metadataArrivalNs = 300L))
        assertFrame(clock, 5_000_000L, 400L)
        assertTrue(clock.setDelayUs(1_000_000L))
        assertFrame(clock, 4_000_000L, 400L)
        assertTrue(clock.setDelayUs(-500_000L))
        assertFrame(clock, 5_500_000L, 400L)
        assertFalse(clock.setDelayUs(-500_000L))
        assertEquals(5_500_000L, clock.scriptTimeUsOrZero())
    }

    @Test
    fun nextFrameUsesSameDelayButNeverReusesPreviousDeadline() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        clock.setDelayUs(1_000_000L)
        clock.publish(owner, 5_000_000L, 400L)
        clock.publish(owner, 6_000_000L, 500L)
        assertFrame(clock, 5_000_000L, 500L)
    }

    @Test
    fun resetRetiresOldFrameCallbackAndRetainsDelayWithoutOldTimestamp() {
        val clock = AssFrameTimeline()
        val old = clock.beginOwner()
        clock.setDelayUs(1_000_000L)
        clock.publish(old, 9_000_000L, 100L, metadataArrivalNs = 90L)
        clock.resetSource()
        assertFalse(clock.snapshot().hasFrame)
        assertFalse(clock.publish(old, 12_000_000L, 110L, metadataArrivalNs = 100L))

        val current = clock.beginOwner()
        assertFalse(clock.snapshot().hasFrame)
        assertTrue(clock.publish(current, 2_000_000L, 200L, metadataArrivalNs = 190L))
        clock.retireOwner(old)
        assertFalse(clock.publish(old, 20_000_000L, 300L, metadataArrivalNs = 290L))
        assertFrame(clock, 1_000_000L, 200L)

        clock.retireOwner(current)
        assertFalse(clock.snapshot().hasFrame)
        assertFalse(clock.publish(current, 3_000_000L, 300L))
    }

    @Test
    fun onlyCurrentMetadataCallbackCanRefreshExistingTunnelingClock() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        assertTrue(clock.needsFallback(owner, nowNs = 500L, timeoutNs = 100L))
        assertTrue(clock.publish(owner, 1_000_000L, 500L, metadataArrivalNs = 450L))
        assertFalse(clock.needsFallback(owner, nowNs = 550L, timeoutNs = 100L))
        assertTrue(clock.needsFallback(owner, nowNs = 551L, timeoutNs = 100L))
        assertTrue(clock.publishFallback(owner, 2_000_000L, 560L, nowNs = 551L, timeoutNs = 100L))
        assertTrue(clock.needsFallback(owner, nowNs = 570L, timeoutNs = 100L))

        val current = clock.beginOwner()
        assertFalse(clock.publish(owner, 3_000_000L, 600L, metadataArrivalNs = 590L))
        assertFalse(clock.needsFallback(owner, nowNs = 600L, timeoutNs = 100L))
        assertTrue(clock.needsFallback(current, nowNs = 600L, timeoutNs = 100L))
    }

    @Test
    fun freshMetadataDuringFallbackPositionReadCannotBeOverwrittenByThatFallback() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        assertTrue(clock.needsFallback(owner, nowNs = 1000L, timeoutNs = 100L))
        assertTrue(clock.publish(owner, 5_000_000L, 1010L, metadataArrivalNs = 1002L))
        assertFalse(clock.publishFallback(owner, 4_999_000L, 1000L, nowNs = 1005L, timeoutNs = 100L))
        assertFrame(clock, 5_000_000L, 1010L)
        clock.resetSource()
        assertFalse(clock.publishFallback(owner, 9_000_000L, 1020L, nowNs = 2000L, timeoutNs = 100L))
        assertFalse(clock.snapshot().hasFrame)
    }

    @Test
    fun invalidSentinelNeverReplacesLatestValidFrameAndPrerollRemainsValid() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        assertFalse(clock.publish(owner, C.TIME_UNSET, 100L))
        assertFalse(clock.snapshot().hasFrame)
        assertTrue(clock.publish(owner, -10_000L, 200L))
        assertFalse(clock.publish(owner, C.TIME_END_OF_SOURCE, 300L))
        assertFalse(clock.publish(owner, Long.MAX_VALUE, 300L))
        assertFrame(clock, -10_000L, 200L)
        assertTrue(clock.publish(owner, 0L, C.TIME_UNSET))
        assertFrame(clock, 0L, 0L)
    }

    @Test
    fun revisionRetiresDelayAndOwnerWorkButNotOrdinaryNewFrames() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        clock.publish(owner, 5_000_000L, 400L)
        val beforeNewFrame = clock.snapshot()
        clock.publish(owner, 6_000_000L, 500L)
        assertTrue(clock.admitsPublication(beforeNewFrame.revision))
        clock.setDelayUs(1_000_000L)
        assertFalse(clock.admitsPublication(beforeNewFrame.revision))
        val current = clock.snapshot()
        assertTrue(clock.admitsPublication(current.revision))
        assertTrue(clock.retireOwner(owner))
        assertFalse(clock.admitsPublication(current.revision))
        val cleared = clock.snapshot()
        assertFalse(cleared.hasFrame)
        assertTrue(clock.admitsPublication(cleared.revision))
        clock.beginOwner()
        assertFalse(clock.admitsPublication(cleared.revision))
    }

    @Test
    fun immediateLastFrameAndMalformedDeadlineNeverCauseUnboundedWorkerSleep() {
        val now = 5_000_000_000L
        for (absent in listOf(0L, C.TIME_UNSET, C.TIME_END_OF_SOURCE)) {
            assertEquals(0L, assFrameWaitNs(absent, now))
            assertFalse(assFrameIsLate(absent, now))
        }
        // Preserve the existing 8ms lead for ordinary scheduled frames up to the pinned threshold.
        assertEquals(22_000_000L, assFrameWaitNs(now + 30_000_000L, now))
        // With the wait before native lock, account for the previously measured 3ms blend.
        assertEquals(19_000_000L, assFrameWaitNs(now + 30_000_000L, now, previousBlendNs = 3_000_000L))
        assertEquals(42_000_000L, assFrameWaitNs(now + 50_000_000L, now))
        assertEquals(0L, assFrameWaitNs(now + 7_000_000L, now))
        assertFalse(assFrameIsLate(now + 7_000_000L, now))
        assertEquals(0L, assFrameWaitNs(now - 1L, now))
        assertTrue(assFrameIsLate(now - 1L, now))
        assertEquals(50_000_000L, assFrameWaitNs(Long.MAX_VALUE, now))
        assertEquals(0L, assFrameWaitNs(Long.MIN_VALUE + 2L, 0L))

        // A NanoTime rollover must preserve short, legitimate future deadlines.
        val nearWrap = Long.MAX_VALUE - 5_000_000L
        val wrappedDeadline = (Long.MIN_VALUE + 4_999_999L)
        assertEquals(2_000_000L, assFrameWaitNs(wrappedDeadline, nearWrap))
        assertFalse(assFrameIsLate(wrappedDeadline, nearWrap))
    }

    @Test
    fun subtractionAndFallbackConversionCannotWrapAtExtremeTimestamps() {
        val clock = AssFrameTimeline()
        val owner = clock.beginOwner()
        clock.setDelayUs(1000L)
        assertTrue(clock.publish(owner, Long.MIN_VALUE + 2L, 0L))
        assertEquals(Long.MIN_VALUE, clock.snapshot().scriptTimeUs)
        clock.setDelayUs(-1000L)
        assertTrue(clock.publish(owner, Long.MAX_VALUE - 2L, 0L))
        assertEquals(Long.MAX_VALUE, clock.snapshot().scriptTimeUs)

        assertNull(assPresentationUsFromPositionMs(C.TIME_UNSET))
        assertNull(assPresentationUsFromPositionMs(-1L))
        assertNull(assPresentationUsFromPositionMs(Long.MAX_VALUE))
        assertEquals(5_000_000L, assPresentationUsFromPositionMs(5000L))
        val bound = Long.MAX_VALUE / 1000L
        assertEquals(bound * 1000L, assPresentationUsFromPositionMs(bound))
        assertNull(assPresentationUsFromPositionMs(bound + 1L))
    }
}

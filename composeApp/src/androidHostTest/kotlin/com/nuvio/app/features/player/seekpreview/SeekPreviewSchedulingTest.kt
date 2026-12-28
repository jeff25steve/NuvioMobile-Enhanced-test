package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeekPreviewSchedulingTest {
    @Test
    fun cacheHitRequiresFrameWithinTwoSecondRefreshTolerance() {
        assertTrue(isSeekPreviewCacheHitUsable(8_000L, 10_000L, 2_000L))
        assertTrue(isSeekPreviewCacheHitUsable(12_000L, 10_000L, 2_000L))
        assertFalse(isSeekPreviewCacheHitUsable(7_999L, 10_000L, 2_000L))
        assertFalse(isSeekPreviewCacheHitUsable(12_001L, 10_000L, 2_000L))
        assertFalse(isSeekPreviewCacheHitUsable(12_000L, 20_000L, 2_000L))
        assertFalse(isSeekPreviewCacheHitUsable(null, 10_000L, 2_000L))
    }

    @Test
    fun prefetchCallbackAcceptsLatestPreviousKeyframeAcrossLongGops() {
        val exactKeyframeCached = listOf(1_000L, 12_000L, 30_000L, 31_000L)
        assertTrue(isSeekPreviewPrefetchResultForTarget(30_000L, 30_000L, exactKeyframeCached))

        val longGopKeyframes = listOf(1_000L, 12_000L, 31_000L)
        assertTrue(isSeekPreviewPrefetchResultForTarget(12_000L, 30_000L, longGopKeyframes))

        // A delayed callback from an older request must not acknowledge the target when a
        // newer keyframe at or before it is already cached.
        val newerKeyframeAlreadyCached = listOf(1_000L, 12_000L, 28_000L, 31_000L)
        assertFalse(isSeekPreviewPrefetchResultForTarget(12_000L, 30_000L, newerKeyframeAlreadyCached))

        assertFalse(isSeekPreviewPrefetchResultForTarget(30_001L, 30_000L, longGopKeyframes))
        assertFalse(isSeekPreviewPrefetchResultForTarget(-1L, 30_000L, longGopKeyframes))
    }

    @Test
    fun prefetchChecksAnArrivingFrameBeforeEvictionOrBlankSuppression() {
        assertTrue(isSeekPreviewPrefetchResultForTarget(12_000L, 30_000L, listOf(1_000L, 31_000L)))
        assertFalse(isSeekPreviewPrefetchResultForTarget(12_000L, 30_000L, listOf(28_000L, 31_000L)))
    }

    @Test
    fun localPreviewTargetsAreScheduledBeforeCoarseWholeTitleCoverage() {
        val targets = seekPreviewPrefetchTargets(
            anchorMs = 3_600_000L,
            durationMs = 7_200_000L,
            stepMs = 150_000L,
            targetCount = 48,
        ).toList()

        assertEquals(48, targets.size)
        assertEquals(3_600_000L, targets.first())
        assertEquals(3_605_000L, targets[1])
        assertEquals(3_595_000L, targets[2])
        assertEquals(3_610_000L, targets[3])
        assertEquals(targets.size, targets.toSet().size)
        assertTrue(targets.all { it in 0L..7_200_000L })
    }

    @Test
    fun localPrefetchTargetsRespectTimelineBoundariesAndRemainUnique() {
        val targets = seekPreviewPrefetchTargets(
            anchorMs = 1_000L,
            durationMs = 8_000L,
            stepMs = 3_000L,
            targetCount = 10,
            localOffsetsMs = listOf(5_000L, 10_000L),
        ).toList()

        assertEquals(4, targets.size)
        assertEquals(listOf(1_000L, 6_000L, 4_000L, 7_000L), targets)
    }

    @Test
    fun prefetchTargetsTerminateAtLongMaximumDuration() {
        val duration = Long.MAX_VALUE
        val targets = seekPreviewPrefetchTargets(
            anchorMs = duration / 2,
            durationMs = duration,
            stepMs = duration / 48,
            targetCount = 48,
        ).toList()

        assertEquals(48, targets.size)
        assertEquals(targets.size, targets.toSet().size)
        assertTrue(targets.all { it in 0L..duration })
    }

    @Test
    fun speculationRequiresVisibleControlsAndAnIdlePlayer() {
        assertTrue(shouldRunSeekPreviewSpeculation(true, true, false, false, true))
        assertFalse(shouldRunSeekPreviewSpeculation(false, true, false, false, true))
        assertFalse(shouldRunSeekPreviewSpeculation(true, false, false, false, true))
        assertFalse(shouldRunSeekPreviewSpeculation(true, true, true, false, true))
        assertFalse(shouldRunSeekPreviewSpeculation(true, true, false, true, true))
        assertFalse(shouldRunSeekPreviewSpeculation(true, true, false, false, false))
    }
}

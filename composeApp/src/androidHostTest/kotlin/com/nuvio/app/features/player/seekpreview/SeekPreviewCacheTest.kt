package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeekPreviewCacheTest {
    @Test
    fun frameSizeIsMeasuredOncePerInsertionEvenWhenTheCacheIsFull() {
        var measurements = 0
        val cache = SeekPreviewFrameCache<Long>(100, 24L * 1024 * 1024) {
            measurements++
            it
        }
        repeat(1_000) { cache[it.toLong()] = 320L * 180 * 4 }
        assertEquals(900L, cache.keys.first())
        assertEquals(23_040_000L, cache.retainedBytes)
        assertEquals(1_000, measurements)
    }

    @Test
    fun lookupPromotionReplacementAndClearPreserveEvictionAndByteAccounting() {
        val cache = SeekPreviewFrameCache<Long>(3, 10L) { it }
        cache[1L] = 4L
        cache[2L] = 3L
        cache[3L] = 3L
        assertEquals(4L, cache[1L])
        assertEquals(listOf(1L, 2L, 3L), cache.keys.toList())
        assertEquals(4L, cache.promote(1L))
        cache[3L] = 6L
        assertEquals(listOf(1L, 3L), cache.keys.toList())
        assertEquals(10L, cache.retainedBytes)
        cache[3L] = 1L
        assertEquals(5L, cache.retainedBytes)
        cache.clear()
        cache[4L] = 10L
        assertEquals(listOf(4L), cache.keys.toList())
        assertEquals(10L, cache.retainedBytes)
    }

    @Test
    fun cacheEvictsOldestEntriesWhenByteBudgetIsExceeded() {
        val cache = SeekPreviewFrameCache<Long>(100, 40L) { it }
        cache[1L] = 10L
        cache[2L] = 20L
        cache[3L] = 30L

        assertEquals(listOf(3L), cache.keys.toList())
        assertEquals(30L, cache.retainedBytes)
    }

    @Test
    fun cacheEvictsOldestEntriesWhenEntryLimitIsExceeded() {
        val cache = SeekPreviewFrameCache<Long>(2, 1_000L) { it }
        cache[1L] = 8L
        cache[2L] = 8L
        cache[3L] = 8L

        assertEquals(listOf(2L, 3L), cache.keys.toList())
        assertEquals(16L, cache.retainedBytes)
    }

    @Test
    fun cacheDropsAnOversizedNewestFrameInsteadOfBreakingTheBudget() {
        val cache = SeekPreviewFrameCache<Long>(100, 64L) { it }
        cache[1L] = 100L

        assertTrue(cache.keys.isEmpty())
        assertEquals(0L, cache.retainedBytes)
    }

    @Test
    fun cacheTreatsNegativeSizesAndLimitsAsZero() {
        val cache = SeekPreviewFrameCache<Long>(-1, -1L) { it }
        cache[1L] = -5L
        cache[2L] = 10L

        assertTrue(cache.keys.isEmpty())
        assertEquals(0L, cache.retainedBytes)
    }

    @Test
    fun cacheAvoidsOverflowWhenAddingToAFullByteBudget() {
        val cache = SeekPreviewFrameCache<Long>(100, Long.MAX_VALUE) { it }
        cache[1L] = Long.MAX_VALUE
        cache[2L] = 1L

        assertEquals(listOf(2L), cache.keys.toList())
        assertEquals(1L, cache.retainedBytes)
    }

    @Test
    fun previewDistanceRejectsDistantAndInvalidFrames() {
        assertTrue(isSeekPreviewFrameWithinDistance(2_000L, 3_000L, 1_000L))
        assertFalse(isSeekPreviewFrameWithinDistance(1_000L, 3_001L, 2_000L))
        assertFalse(isSeekPreviewFrameWithinDistance(-1L, 1_000L, 2_000L))
        assertFalse(isSeekPreviewFrameWithinDistance(1_000L, 1_000L, -1L))
    }

    @Test
    fun previewDistanceHandlesLongTimelinePositionsWithoutAbsoluteValueOverflow() {
        assertTrue(isSeekPreviewFrameWithinDistance(Long.MAX_VALUE, Long.MAX_VALUE - 1L, 1L))
        assertFalse(isSeekPreviewFrameWithinDistance(Long.MAX_VALUE, 0L, 2_000L))
    }

    @Test
    fun nearestCachedFrameIgnoresDistantFramesAndSelectsTheClosestValidFrame() {
        assertEquals(
            10_400L,
            nearestSeekPreviewCachePosition(
                cachePositions = listOf(1_000L, 9_500L, 10_400L, 20_000L),
                requestedPositionMs = 10_000L,
                maxDistanceMs = 1_000L,
            ),
        )
        assertEquals(
            null,
            nearestSeekPreviewCachePosition(
                cachePositions = listOf(1_000L, 20_000L),
                requestedPositionMs = 10_000L,
                maxDistanceMs = 1_000L,
            ),
        )
    }

    @Test
    fun nearestKeyframeRemainsAvailableAsFallbackAcrossLongGops() {
        assertEquals(
            12_000L,
            nearestSeekPreviewCachePositionAtOrBeforeTarget(
                cachePositions = listOf(1_000L, 12_000L, 21_000L, 28_000L),
                requestedPositionMs = 20_000L,
                maxDistanceMs = Long.MAX_VALUE,
            ),
        )
        assertFalse(isSeekPreviewCacheHitUsable(12_000L, 20_000L, 2_000L))
    }

    @Test
    fun nearestCachedFrameHandlesMaximumTimelinePositionWithoutOverflow() {
        assertEquals(
            Long.MAX_VALUE - 1L,
            nearestSeekPreviewCachePosition(
                cachePositions = listOf(0L, Long.MAX_VALUE - 1L),
                requestedPositionMs = Long.MAX_VALUE,
                maxDistanceMs = 1L,
            ),
        )
    }

    @Test
    fun nativeThumbnailAtOrBeforeTargetRemainsPublishableAcrossLongGops() {
        assertTrue(shouldPublishSeekPreviewFrame(9_500L, 10_000L, null))
        assertTrue(shouldPublishSeekPreviewFrame(2_000L, 10_000L, null))
        assertTrue(shouldPublishSeekPreviewFrame(9_500L, null, 10_000L))
        assertFalse(shouldPublishSeekPreviewFrame(10_001L, 10_000L, null))
        assertFalse(shouldPublishSeekPreviewFrame(-1L, 10_000L, null))
        assertFalse(shouldPublishSeekPreviewFrame(9_500L, null, null))
    }

    @Test
    fun prefetchTargetsTerminateWithoutOverflowForMaximumDuration() {
        val durationMs = Long.MAX_VALUE
        val anchorMs = durationMs / 2
        val stepMs = (durationMs / 48L).coerceAtLeast(30_000L)

        val targets = seekPreviewPrefetchTargets(anchorMs, durationMs, stepMs).toList()

        assertTrue(targets.isNotEmpty())
        assertEquals(anchorMs, targets.first())
        assertTrue(targets.size < 100)
        assertTrue(targets.all { it in 0L..durationMs })
        assertEquals(targets.size, targets.toSet().size)
    }

    @Test
    fun prefetchTargetsStopAtBothTimelineBoundaries() {
        assertEquals(
            listOf(5L, 8L, 2L),
            seekPreviewPrefetchTargets(anchorMs = 5L, durationMs = 8L, stepMs = 3L).toList(),
        )
    }
}

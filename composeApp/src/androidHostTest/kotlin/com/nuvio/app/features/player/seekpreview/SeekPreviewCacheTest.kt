package com.nuvio.app.features.player.seekpreview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeekPreviewCacheTest {
    @Test
    fun cacheEvictsOldestEntriesWhenByteBudgetIsExceeded() {
        val cache = linkedMapOf(1L to 10L, 2L to 20L, 3L to 30L)

        val retained = trimSeekPreviewCache(
            cache = cache,
            maxEntries = 100,
            maxBytes = 40L,
            sizeInBytes = { it },
        )

        assertEquals(listOf(3L), cache.keys.toList())
        assertEquals(30L, retained)
    }

    @Test
    fun cacheEvictsOldestEntriesWhenEntryLimitIsExceeded() {
        val cache = linkedMapOf(1L to 8L, 2L to 8L, 3L to 8L)

        val retained = trimSeekPreviewCache(
            cache = cache,
            maxEntries = 2,
            maxBytes = 1_000L,
            sizeInBytes = { it },
        )

        assertEquals(listOf(2L, 3L), cache.keys.toList())
        assertEquals(16L, retained)
    }

    @Test
    fun cacheDropsAnOversizedNewestFrameInsteadOfBreakingTheBudget() {
        val cache = linkedMapOf(1L to 100L)

        val retained = trimSeekPreviewCache(
            cache = cache,
            maxEntries = 100,
            maxBytes = 64L,
            sizeInBytes = { it },
        )

        assertTrue(cache.isEmpty())
        assertEquals(0L, retained)
    }

    @Test
    fun cacheTreatsNegativeSizesAndLimitsAsZero() {
        val cache = linkedMapOf(1L to -5L, 2L to 10L)

        val retained = trimSeekPreviewCache(
            cache = cache,
            maxEntries = -1,
            maxBytes = -1L,
            sizeInBytes = { it },
        )

        assertTrue(cache.isEmpty())
        assertEquals(0L, retained)
    }

    @Test
    fun cacheRecomputesRemainingBytesAfterSaturatedInitialTotal() {
        val cache = linkedMapOf(1L to Long.MAX_VALUE, 2L to 1L)

        val retained = trimSeekPreviewCache(
            cache = cache,
            maxEntries = 100,
            maxBytes = 100L,
            sizeInBytes = { it },
        )

        assertEquals(listOf(2L), cache.keys.toList())
        assertEquals(1L, retained)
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

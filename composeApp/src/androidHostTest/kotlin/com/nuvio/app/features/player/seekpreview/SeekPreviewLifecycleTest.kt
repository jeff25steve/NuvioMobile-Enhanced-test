package com.nuvio.app.features.player.seekpreview

import android.graphics.Bitmap
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeekPreviewLifecycleTest {
    @Test
    fun imageFitsNarrowTracksAndShortWindowsAtAnyDensity() {
        for (density in listOf(1f, 1.5f, 2f, 2.75f, 3f, 4f)) {
            for (width in listOf(0, 60, 112, 320, 720, 1_280)) {
                for (height in listOf(240, 360, 800)) {
                    for (ratio in listOf(1f, 4f / 3, 16f / 9, 2.4f)) {
                        val track = (width * density).toInt()
                        val window = (height * density).toInt()
                        val size = seekPreviewImageSize(track, window, density, ratio)
                        assertTrue(size.width in 0..track)
                        assertTrue(size.width <= 164 * density + 0.5f)
                        assertTrue(size.height <= minOf(window * 0.23f, 108 * density) + 0.5f)
                        assertTrue(kotlin.math.abs(size.height - size.width / ratio) <= 1f)
                    }
                }
            }
        }
    }

    @Test
    fun previewRemainsLegibleAndUsesBoundedRealPixels() {
        val wide = 16f / 9
        assertEquals(124, seekPreviewImageSize(320, 640, 1f, wide).width)
        assertEquals(144, seekPreviewImageSize(720, 360, 1f, wide).width)
        assertEquals(164, seekPreviewImageSize(1280, 800, 1f, wide).width)
        assertEquals(108, seekPreviewImageSize(1280, 800, 1f, 1f).height)
        assertEquals(320, seekPreviewDecodeWidthPx(2f))
        assertEquals(384, seekPreviewDecodeWidthPx(2.75f))
        assertEquals(216, seekPreviewTargetShortSidePx(seekPreviewDecodeWidthPx(4f)))
    }

    @Test
    fun closedFeedSkipsThumbnailDecode() {
        var decodeStarted = false

        val bitmap = decodeSeekPreviewThumbnailWhileOpen(
            isClosed = { true },
            decode = { decodeStarted = true; "bitmap" },
        )

        assertNull(bitmap)
        assertFalse(decodeStarted)
    }

    @Test
    fun thumbnailDecodedDuringCloseIsDiscarded() {
        var closed = false

        val bitmap = decodeSeekPreviewThumbnailWhileOpen(
            isClosed = { closed },
            decode = { closed = true; "bitmap" },
        )

        assertNull(bitmap)
    }

    @Test
    fun cancellationFromAnInvalidatedSourceDoesNotEndThePreviewWorker() {
        assertTrue(isSeekPreviewSourceCancellationStale(generation = 2, currentGeneration = 3))
        assertFalse(isSeekPreviewSourceCancellationStale(generation = 3, currentGeneration = 3))
    }

    @Test
    fun releasedOrDisposedSourceGenerationCannotPublishAFrame() {
        assertTrue(canUseSeekPreviewSource(generation = 4, currentGeneration = 4, disposed = false))
        assertFalse(canUseSeekPreviewSource(generation = 4, currentGeneration = 5, disposed = false))
        assertFalse(canUseSeekPreviewSource(generation = 4, currentGeneration = 4, disposed = true))
    }


    @Test
    fun exactCachedThumbnailPositionDoesNotNeedAnotherDecodeRequest() {
        assertTrue(isSeekPreviewFrameCachedAtExactPosition(12_000L, 12_000L))
    }

    @Test
    fun nearbyCachedThumbnailDoesNotSuppressARequestForTheExactPosition() {
        assertFalse(isSeekPreviewFrameCachedAtExactPosition(12_000L, 12_001L))
    }

    @Test
    fun missingCachedThumbnailDoesNotSuppressARequest() {
        assertFalse(isSeekPreviewFrameCachedAtExactPosition(null, 12_000L))
    }

    @Test
    fun queuedThumbnailWantsCoalesceToTheLatestRequestedPosition() {
        val pending = LatestSeekPreviewWant()

        pending.offer(positionMs = 1_000L, showingMs = 900L)
        pending.offer(positionMs = 2_000L, showingMs = 1_000L)
        pending.offer(positionMs = 3_000L, showingMs = 2_000L)

        assertEquals(SeekPreviewWant(3_000L, 2_000L), pending.take())
        assertNull(pending.take())
    }

    @Test
    fun clearingPendingThumbnailWantDropsStaleWorkOnClose() {
        val pending = LatestSeekPreviewWant()
        pending.offer(positionMs = 5_000L, showingMs = null)

        pending.clear()

        assertNull(pending.take())
        assertFalse(pending.hasPending())
    }

    @Test
    fun seekPreviewShortSideScalesFromTheRequestedLandscapeWidth() {
        assertEquals(180, seekPreviewTargetShortSidePx(320))
        assertEquals(90, seekPreviewTargetShortSidePx(160))
        assertEquals(16, seekPreviewTargetShortSidePx(1))
    }

    @Test
    fun seekPreviewAspectRatioBoundsPortraitFramesToTheSquareBubble() {
        assertEquals(1f, seekPreviewDisplayAspectRatio(180, 320))
    }

    @Test
    fun seekPreviewAspectRatioRetainsWideLandscapeBounds() {
        assertEquals(16f / 9f, seekPreviewDisplayAspectRatio(320, 180))
        assertEquals(2.4f, seekPreviewDisplayAspectRatio(480, 180))
    }

    @Test
    fun invalidSeekPreviewDimensionsUseTheLandscapeFallback() {
        assertEquals(16f / 9f, seekPreviewDisplayAspectRatio(0, 180))
    }

    @Test
    fun fallbackBucketResolutionIsBoundedToTwoSecondsForLongTitles() {
        assertEquals(1_000L, seekPreviewBucketDurationMs(60_000L))
        assertEquals(2_000L, seekPreviewBucketDurationMs(7_200_000L))
        assertEquals(2_000L, seekPreviewBucketDurationMs(Long.MAX_VALUE))
    }

    @Test
    fun longTitleBucketRoundingKeepsFallbackPreviewWithinOneSecond() {
        assertEquals(2_000L, bucketFor(2_500L, 7_200_000L))
        assertEquals(4_000L, bucketFor(3_500L, 7_200_000L))
    }

    @Test
    fun bucketRoundingClampsNegativeAndLongMaximumPositionsSafely() {
        assertEquals(0L, bucketFor(-1L, 60_000L))
        assertEquals(Long.MAX_VALUE, bucketFor(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun cachedFallbackFramesAreRejectedWhenTooFarFromTheRequestedPosition() {
        assertTrue(isSeekPreviewFrameWithinDistance(8_000L, 10_000L, 2_000L))
        assertFalse(isSeekPreviewFrameWithinDistance(7_999L, 10_000L, 2_000L))
    }

    @Test
    fun previewFrameReadbackRunsOnlyForAnActiveRequest() {
        assertTrue(shouldReadSeekPreviewFrame(hasActiveRequest = true, isReleased = false))
        assertFalse(shouldReadSeekPreviewFrame(hasActiveRequest = false, isReleased = false))
        assertFalse(shouldReadSeekPreviewFrame(hasActiveRequest = true, isReleased = true))
    }

    @Test
    fun cancellingPendingFrameUnblocksWaiterAndClearsPendingReference() {
        val future = CompletableFuture<Bitmap>()
        val pending = AtomicReference<CompletableFuture<Bitmap>?>(future)

        cancelPendingSeekPreviewFrame(pending)

        assertTrue(future.isCancelled)
        assertNull(pending.get())
        assertFailsWith<CancellationException> { future.get() }
    }
}

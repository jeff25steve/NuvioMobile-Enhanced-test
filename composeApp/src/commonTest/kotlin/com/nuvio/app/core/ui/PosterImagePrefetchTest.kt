package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PosterImagePrefetchTest {
    @Test
    fun customPosterKeepsOriginalAsFallback() {
        assertEquals(
            ResolvedPosterImageUrls(
                primaryUrl = "https://images.example/custom.jpg",
                fallbackUrl = "https://images.example/original.jpg",
            ),
            resolvePosterImageUrls(
                imageUrl = "https://images.example/custom.jpg",
                fallbackImageUrl = "https://images.example/original.jpg",
            ),
        )
    }

    @Test
    fun blankCustomPosterUsesOriginalArtworkAsPrimary() {
        assertEquals(
            ResolvedPosterImageUrls(
                primaryUrl = "https://images.example/original.jpg",
                fallbackUrl = null,
            ),
            resolvePosterImageUrls(
                imageUrl = " ",
                fallbackImageUrl = "https://images.example/original.jpg",
            ),
        )
    }

    @Test
    fun matchingPrimaryAndFallbackAreNotRequestedTwice() {
        assertEquals(
            ResolvedPosterImageUrls(
                primaryUrl = "https://images.example/poster.jpg",
                fallbackUrl = null,
            ),
            resolvePosterImageUrls(
                imageUrl = "https://images.example/poster.jpg",
                fallbackImageUrl = "https://images.example/poster.jpg",
            ),
        )
    }

    @Test
    fun missingArtworkReturnsNoImageUrl() {
        assertEquals(
            ResolvedPosterImageUrls(primaryUrl = null, fallbackUrl = null),
            resolvePosterImageUrls(imageUrl = null, fallbackImageUrl = " "),
        )
    }

    @Test
    fun prefetchWindowStartsAfterLazyRowCacheNeighboursAndIsBounded() {
        assertEquals(3..8, posterPrefetchRange(lastVisibleIndex = 0, itemCount = 20))
        assertEquals(12..17, posterPrefetchRange(lastVisibleIndex = 9, itemCount = 20))
    }

    @Test
    fun prefetchWindowClampsAtTheEndAndRejectsEmptyOrUnmeasuredLists() {
        assertEquals(18..19, posterPrefetchRange(lastVisibleIndex = 15, itemCount = 20))
        assertEquals(null, posterPrefetchRange(lastVisibleIndex = 18, itemCount = 20))
        assertEquals(null, posterPrefetchRange(lastVisibleIndex = -1, itemCount = 20))
        assertEquals(null, posterPrefetchRange(lastVisibleIndex = 0, itemCount = 0))
    }

    @Test
    fun prefetchRangeUsesOverflowSafeArithmeticNearTheLargestListIndex() {
        assertEquals(
            null,
            posterPrefetchRange(lastVisibleIndex = Int.MAX_VALUE - 1, itemCount = Int.MAX_VALUE),
        )
        assertEquals(
            null,
            posterPrefetchRange(lastVisibleIndex = Int.MAX_VALUE, itemCount = Int.MAX_VALUE),
        )
    }

    @Test
    fun movingThePrefetchWindowDisposesRequestsThatAreNoLongerUseful() {
        val active = mutableMapOf(3 to "three", 4 to "four", 5 to "five")
        val disposed = mutableListOf<String>()

        disposePosterPrefetchRequestsOutsideWindow(
            activeRequests = active,
            requiredIndexes = 5..7,
            dispose = disposed::add,
        )

        assertEquals(setOf("three", "four"), disposed.toSet())
        assertEquals(mapOf(5 to "five"), active)
    }

    @Test
    fun leavingThePrefetchWindowDisposesEveryOutstandingRequest() {
        val active = mutableMapOf(3 to "three", 4 to "four")
        val disposed = mutableListOf<String>()

        disposePosterPrefetchRequestsOutsideWindow(
            activeRequests = active,
            requiredIndexes = null,
            dispose = disposed::add,
        )

        assertEquals(setOf("three", "four"), disposed.toSet())
        assertEquals(emptyMap(), active)
    }

    @Test
    fun stalePosterRequestsAreRemovedBeforeDisposalCallbacksRun() {
        val active = mutableMapOf(3 to "stale-first", 4 to "stale-second")
        val disposed = mutableListOf<String>()
        disposePosterPrefetchRequestsOutsideWindow(active, null) { request ->
            disposed += request
            active[9] = "replacement"
        }
        assertEquals(mapOf(9 to "replacement"), active)
        assertEquals(listOf("stale-first", "stale-second"), disposed)
    }

    @Test
    fun disposingARequestGroupDisposesEveryChildExactlyOnce() {
        val disposed = mutableListOf<String>()
        val group = PosterPrefetchRequestGroup<String>(disposeRequest = { request -> disposed += request })

        group.add("primary")
        group.add("fallback")

        group.dispose()

        assertEquals(listOf("primary", "fallback"), disposed)
        assertTrue(group.isDisposed)
    }

    @Test
    fun disposingARequestGroupTwiceDoesNotDisposeChildrenTwice() {
        val disposed = mutableListOf<String>()
        val group = PosterPrefetchRequestGroup<String>(disposeRequest = { request -> disposed += request })
        group.add("primary")

        group.dispose()
        group.dispose()

        assertEquals(listOf("primary"), disposed)
    }

    @Test
    fun addingAChildAfterDisposalDisposesItImmediately() {
        val disposed = mutableListOf<String>()
        val group = PosterPrefetchRequestGroup<String>(disposeRequest = { request -> disposed += request })
        group.dispose()

        group.add("late")

        assertEquals(listOf("late"), disposed)
        assertTrue(group.isDisposed)
    }

    @Test
    fun lateFallbackRequestCannotBeRetainedAfterTheWindowLeaves() {
        val disposed = mutableListOf<String>()
        val group = PosterPrefetchRequestGroup<String>(disposeRequest = { request -> disposed += request })
        group.add("primary")

        group.dispose()
        group.add("fallback")

        assertEquals(listOf("primary", "fallback"), disposed)
        assertTrue(group.isDisposed)
    }

    @Test
    fun aDistinctFallbackUrlIsPrefetched() {
        assertEquals(
            "https://images.example/original.jpg",
            resolvePosterPrefetchFallbackUrl(
                imageUrl = "https://images.example/custom.jpg",
                fallbackImageUrl = "https://images.example/original.jpg",
            ),
        )
    }

    @Test
    fun blankOrDuplicateFallbackUrlsAreNotPrefetched() {
        assertEquals(
            null,
            resolvePosterPrefetchFallbackUrl(
                imageUrl = "https://images.example/poster.jpg",
                fallbackImageUrl = " ",
            ),
        )
        assertEquals(
            null,
            resolvePosterPrefetchFallbackUrl(
                imageUrl = "https://images.example/poster.jpg",
                fallbackImageUrl = "https://images.example/poster.jpg",
            ),
        )
        assertEquals(
            null,
            resolvePosterPrefetchFallbackUrl(
                imageUrl = "https://images.example/poster.jpg",
                fallbackImageUrl = null,
            ),
        )
    }
}

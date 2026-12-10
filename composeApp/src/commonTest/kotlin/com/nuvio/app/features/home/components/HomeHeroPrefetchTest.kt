package com.nuvio.app.features.home.components

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeHeroPrefetchTest {
    @Test
    fun heroMetadataWindowContainsOnlyPreviousCurrentAndNextPages() {
        assertEquals(listOf(3, 5, 4), heroVisiblePageIndexes(currentPage = 4, itemCount = 8))
    }

    @Test
    fun heroMetadataWindowClampsAtTheFirstPage() {
        assertEquals(listOf(0, 1), heroVisiblePageIndexes(currentPage = 0, itemCount = 8))
    }

    @Test
    fun heroMetadataWindowContainsOnlyOnePageForASingleItem() {
        assertEquals(listOf(0), heroVisiblePageIndexes(currentPage = 0, itemCount = 1))
    }

    @Test
    fun heroMetadataWindowIsEmptyWhenThereAreNoItems() {
        assertEquals(emptyList(), heroVisiblePageIndexes(currentPage = 0, itemCount = 0))
    }

    @Test
    fun metadataOnlyHeroUpdatesKeepArtworkPrefetchInputsStable() {
        val catalogItem = MetaPreview(
            id = "tt1",
            type = "movie",
            name = "Catalog title",
            banner = "https://example.test/backdrop.jpg",
            logo = "https://example.test/logo.png",
            description = "Catalog synopsis",
        )
        val hydratedItem = catalogItem.copy(
            name = "Localized title",
            description = "Hydrated synopsis",
            imdbRating = "8.7",
            genres = listOf("Drama"),
        )

        val beforeHydration = heroPrefetchArtworkInputs(listOf(catalogItem)) { it.banner }
        val afterHydration = heroPrefetchArtworkInputs(listOf(hydratedItem)) { it.banner }

        assertEquals(
            listOf(
                HeroPrefetchArtworkInput(
                    artworkUrl = "https://example.test/backdrop.jpg",
                    logoUrl = "https://example.test/logo.png",
                ),
            ),
            beforeHydration,
        )
        assertEquals(beforeHydration, afterHydration)
    }

    @Test
    fun backdropPrefetchUsesMeasuredHeroBoundsAndCropScale() {
        val size = heroPrefetchSize(widthPx = 1080f, heightPx = 1920f)
        val targets = homeHeroPrefetchTargets(
            artworkUrl = "https://example.test/backdrop.jpg",
            logoUrl = null,
            isCardStyle = false,
            artworkSize = size,
            logoSize = null,
        )

        assertEquals(
            listOf(
                HeroPrefetchTarget(
                    url = "https://example.test/backdrop.jpg",
                    size = HeroPrefetchSize(widthPx = 1080, heightPx = 1920),
                    scale = HeroPrefetchScale.CROP,
                ),
            ),
            targets,
        )
    }

    @Test
    fun fullBleedPrefetchIncludesBoundedFitLogo() {
        val targets = homeHeroPrefetchTargets(
            artworkUrl = "https://example.test/backdrop.jpg",
            logoUrl = "https://example.test/logo.png",
            isCardStyle = false,
            artworkSize = HeroPrefetchSize(widthPx = 1080, heightPx = 720),
            logoSize = HeroPrefetchSize(widthPx = 320, heightPx = 123),
        )

        assertEquals(2, targets.size)
        assertEquals(HeroPrefetchScale.CROP, targets[0].scale)
        assertEquals(HeroPrefetchSize(1080, 720), targets[0].size)
        assertEquals(
            HeroPrefetchTarget(
                url = "https://example.test/logo.png",
                size = HeroPrefetchSize(320, 123),
                scale = HeroPrefetchScale.FIT,
            ),
            targets[1],
        )
    }

    @Test
    fun cardStyleDoesNotPrefetchLogo() {
        val targets = homeHeroPrefetchTargets(
            artworkUrl = "https://example.test/backdrop.jpg",
            logoUrl = "https://example.test/logo.png",
            isCardStyle = true,
            artworkSize = HeroPrefetchSize(widthPx = 1080, heightPx = 720),
            logoSize = HeroPrefetchSize(widthPx = 320, heightPx = 123),
        )

        assertEquals(
            listOf(
                HeroPrefetchTarget(
                    url = "https://example.test/backdrop.jpg",
                    size = HeroPrefetchSize(1080, 720),
                    scale = HeroPrefetchScale.CROP,
                ),
            ),
            targets,
        )
    }

    @Test
    fun logoPrefetchRespectsHorizontalPaddingFractionAndMaximumWidth() {
        val size = heroLogoPrefetchSize(
            heroWidthPx = 1000f,
            horizontalStartPaddingPx = 40f,
            horizontalEndPaddingPx = 60f,
            contentWidthFraction = 0.6f,
            contentMaxWidthPx = 400f,
            logoWidthFraction = 0.8f,
        )

        assertEquals(HeroPrefetchSize(widthPx = 320, heightPx = 123), size)
    }

    @Test
    fun narrowViewportLogoPrefetchStaysWithinAvailableWidth() {
        val size = heroLogoPrefetchSize(
            heroWidthPx = 400f,
            horizontalStartPaddingPx = 24f,
            horizontalEndPaddingPx = 24f,
            contentWidthFraction = 1f,
            contentMaxWidthPx = 480f,
            logoWidthFraction = 0.65f,
        )

        assertEquals(HeroPrefetchSize(widthPx = 229, heightPx = 88), size)
    }

    @Test
    fun invalidOrZeroLogoBoundsSkipOptionalPrefetch() {
        assertNull(
            heroLogoPrefetchSize(
                heroWidthPx = 300f,
                horizontalStartPaddingPx = 150f,
                horizontalEndPaddingPx = 150f,
                contentWidthFraction = 1f,
                contentMaxWidthPx = 200f,
                logoWidthFraction = 0.5f,
            ),
        )
        assertNull(heroPrefetchSize(widthPx = Float.NaN, heightPx = 200f))
        assertNull(heroPrefetchSize(widthPx = 200f, heightPx = 0f))
        assertNull(
            heroLogoPrefetchSize(
                heroWidthPx = Float.NaN,
                horizontalStartPaddingPx = 0f,
                horizontalEndPaddingPx = 0f,
                contentWidthFraction = 1f,
                contentMaxWidthPx = 400f,
                logoWidthFraction = 0.5f,
            ),
        )
    }

    @Test
    fun heroNeighbourPrefetchTargetsWrapAcrossTheEndOfCarousel() {
        val wrappedNext = HeroPrefetchTarget(
            url = "https://example.test/wrapped-next.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val previous = HeroPrefetchTarget(
            url = "https://example.test/previous.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val current = HeroPrefetchTarget(
            url = "https://example.test/current.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )

        val targets = heroNeighbourPrefetchTargets(
            settledPage = 3,
            targetsByItem = listOf(listOf(wrappedNext), emptyList(), listOf(previous), listOf(current)),
        )

        // Page 3's next page wraps to item 0; its previous page is item 2.
        assertEquals(setOf(previous, wrappedNext), targets)
    }

    @Test
    fun heroNeighbourPrefetchTargetsAreEmptyWhenThereIsOnlyOneItem() {
        val onlyTarget = HeroPrefetchTarget(
            url = "https://example.test/only.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )

        assertEquals(
            emptySet(),
            heroNeighbourPrefetchTargets(
                settledPage = 100,
                targetsByItem = listOf(listOf(onlyTarget)),
            ),
        )
    }

    @Test
    fun heroNeighbourPrefetchTargetsDeduplicateSharedArtwork() {
        val shared = HeroPrefetchTarget(
            url = "https://example.test/shared.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )

        assertEquals(
            setOf(shared),
            heroNeighbourPrefetchTargets(
                settledPage = 5,
                targetsByItem = listOf(listOf(shared), listOf(shared)),
            ),
        )
    }

    @Test
    fun heroActivePrefetchTargetsKeepCurrentAndAdjacentPages() {
        val previous = HeroPrefetchTarget(
            url = "https://example.test/previous.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val current = HeroPrefetchTarget(
            url = "https://example.test/current.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val next = HeroPrefetchTarget(
            url = "https://example.test/next.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )

        assertEquals(
            setOf(previous, current, next),
            heroActivePrefetchTargets(
                settledPage = 2,
                targetsByItem = listOf(
                    emptyList(),
                    listOf(previous),
                    listOf(current),
                    listOf(next),
                    emptyList(),
                ),
            ),
        )
    }

    @Test
    fun staleHeroPrefetchRequestsAreDisposedButStillAdjacentRequestsAreKept() {
        val retained = HeroPrefetchTarget(
            url = "https://example.test/retained.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val stale = HeroPrefetchTarget(
            url = "https://example.test/stale.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val activeRequests = mutableMapOf(
            retained to "retained-request",
            stale to "stale-request",
        )
        val disposed = mutableListOf<String>()

        disposeHeroPrefetchRequestsOutsideWindow(
            activeRequests = activeRequests,
            requiredTargets = setOf(retained),
            dispose = disposed::add,
        )

        assertEquals(mapOf(retained to "retained-request"), activeRequests)
        assertEquals(listOf("stale-request"), disposed)
    }

    @Test
    fun allHeroPrefetchRequestsAreDisposedWhenTheWindowBecomesEmpty() {
        val target = HeroPrefetchTarget(
            url = "https://example.test/stale.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val activeRequests = mutableMapOf(target to "stale-request")
        val disposed = mutableListOf<String>()

        disposeHeroPrefetchRequestsOutsideWindow(
            activeRequests = activeRequests,
            requiredTargets = emptySet(),
            dispose = disposed::add,
        )

        assertEquals(emptyMap(), activeRequests)
        assertEquals(listOf("stale-request"), disposed)
    }

    @Test
    fun blankUrlsAndInvalidSizesDoNotCreateOriginalSizeFallbacks() {
        val targets = homeHeroPrefetchTargets(
            artworkUrl = " ",
            logoUrl = "https://example.test/logo.png",
            isCardStyle = false,
            artworkSize = HeroPrefetchSize(widthPx = 0, heightPx = 720),
            logoSize = HeroPrefetchSize(widthPx = 320, heightPx = -1),
        )

        assertEquals(emptyList(), targets)
    }

    @Test
    fun staleRequestsAreRemovedBeforeDisposalCallbacksRun() {
        val staleFirst = HeroPrefetchTarget(
            url = "https://example.test/stale-first.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val staleSecond = HeroPrefetchTarget(
            url = "https://example.test/stale-second.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val addedDuringDisposal = HeroPrefetchTarget(
            url = "https://example.test/added-during-disposal.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val active = linkedMapOf(
            staleFirst to "stale-first-request",
            staleSecond to "stale-second-request",
        )
        val disposed = mutableListOf<String>()

        disposeHeroPrefetchRequestsOutsideWindow(
            activeRequests = active,
            requiredTargets = emptySet(),
            dispose = { request ->
                disposed += request
                active[addedDuringDisposal] = "new-request"
            },
        )

        assertEquals(mapOf(addedDuringDisposal to "new-request"), active)
        assertEquals(listOf("stale-first-request", "stale-second-request"), disposed)
    }

    @Test
    fun staleHeroPrefetchRequestsAreRemovedInOnePassWithoutTouchingRetainedRequests() {
        val retained = HeroPrefetchTarget(
            url = "https://example.test/retained.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val staleFirst = HeroPrefetchTarget(
            url = "https://example.test/stale-first.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val staleSecond = HeroPrefetchTarget(
            url = "https://example.test/stale-second.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val active = linkedMapOf(
            retained to "retained-request",
            staleFirst to "stale-first-request",
            staleSecond to "stale-second-request",
        )
        val disposed = mutableListOf<String>()

        disposeHeroPrefetchRequestsOutsideWindow(
            activeRequests = active,
            requiredTargets = setOf(retained),
            dispose = disposed::add,
        )

        assertEquals(mapOf(retained to "retained-request"), active)
        assertEquals(listOf("stale-first-request", "stale-second-request"), disposed)
    }

    @Test
    fun heroActivePrefetchTargetsCanReuseAnAlreadyComputedNeighbourSet() {
        val current = HeroPrefetchTarget(
            url = "https://example.test/current.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )
        val precomputedNeighbour = HeroPrefetchTarget(
            url = "https://example.test/neighbour.jpg",
            size = HeroPrefetchSize(640, 360),
            scale = HeroPrefetchScale.CROP,
        )

        assertEquals(
            setOf(current, precomputedNeighbour),
            heroActivePrefetchTargets(
                settledPage = 1,
                targetsByItem = listOf(emptyList(), listOf(current), emptyList()),
                neighbourTargets = setOf(precomputedNeighbour),
            ),
        )
    }
}

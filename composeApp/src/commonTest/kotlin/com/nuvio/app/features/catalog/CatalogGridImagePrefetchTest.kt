package com.nuvio.app.features.catalog

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogGridImagePrefetchTest {
    @Test
    fun forwardPrefetchSkipsOneRowAndWarmsTheNextTwoRows() {
        assertEquals(
            20..27,
            catalogGridPosterPrefetchRange(
                firstVisibleIndex = 4,
                lastVisibleIndex = 15,
                itemCount = 48,
                columnCount = 4,
                scrollingBackward = false,
            ),
        )
    }

    @Test
    fun backwardPrefetchSkipsTheAdjacentRowAndWarmsRowsBehindViewport() {
        assertEquals(
            8..15,
            catalogGridPosterPrefetchRange(
                firstVisibleIndex = 20,
                lastVisibleIndex = 31,
                itemCount = 48,
                columnCount = 4,
                scrollingBackward = true,
            ),
        )
    }

    @Test
    fun forwardPrefetchClampsAtTheEndOfTheLoadedCatalogue() {
        assertEquals(
            28..30,
            catalogGridPosterPrefetchRange(
                firstVisibleIndex = 20,
                lastVisibleIndex = 23,
                itemCount = 31,
                columnCount = 4,
                scrollingBackward = false,
            ),
        )
        assertNull(
            catalogGridPosterPrefetchRange(
                firstVisibleIndex = 24,
                lastVisibleIndex = 27,
                itemCount = 31,
                columnCount = 4,
                scrollingBackward = false,
            ),
        )
    }


    @Test
    fun narrowGridsNeverPrefetchBeyondTwoRows() {
        assertEquals(
            10..13,
            catalogGridPosterPrefetchRange(
                firstVisibleIndex = 4,
                lastVisibleIndex = 7,
                itemCount = 30,
                columnCount = 2,
                scrollingBackward = false,
            ),
        )
    }

    @Test
    fun prefetchWorkIsCappedForWideTabletGrids() {
        val range = catalogGridPosterPrefetchRange(
            firstVisibleIndex = 28,
            lastVisibleIndex = 41,
            itemCount = 100,
            columnCount = 7,
            scrollingBackward = false,
        )

        assertEquals(8, range?.count())
        assertEquals(49..56, range)
    }

    @Test
    fun invalidOrUnmeasuredGridWindowsDoNotStartPrefetch() {
        assertNull(catalogGridPosterPrefetchRange(-1, 5, 40, 4, false))
        assertNull(catalogGridPosterPrefetchRange(8, 7, 40, 4, false))
        assertNull(catalogGridPosterPrefetchRange(4, 15, 0, 4, false))
        assertNull(catalogGridPosterPrefetchRange(4, 15, 40, 0, false))
        assertNull(catalogGridPosterPrefetchRange(40, 40, 40, 4, false))
    }

    @Test
    fun rangeArithmeticDoesNotOverflowAtMaximumGridIndexes() {
        assertNull(
            catalogGridPosterPrefetchRange(
                firstVisibleIndex = Int.MAX_VALUE - 8,
                lastVisibleIndex = Int.MAX_VALUE - 1,
                itemCount = Int.MAX_VALUE,
                columnCount = 7,
                scrollingBackward = false,
            ),
        )
    }

    @Test
    fun posterImageSizeMatchesTheActualFixedGridCellBounds() {
        val cellWidth = catalogGridPosterCellWidth(screenWidth = 768.dp, columnCount = 4)

        assertEquals(175.dp, cellWidth)
        assertEquals(DpSize(175.dp, 175.dp), catalogGridPosterImageSize(cellWidth!!, aspectRatio = 1f))
    }

    @Test
    fun invalidGridGeometryDoesNotProduceAnImageSize() {
        assertNull(catalogGridPosterCellWidth(screenWidth = 320.dp, columnCount = 0))
        assertNull(catalogGridPosterImageSize(0.dp, aspectRatio = 0.68f))
        assertNull(catalogGridPosterImageSize(100.dp, aspectRatio = 0f))
    }

    @Test
    fun customPosterFallbackIdentityIsOnlyAddedWhenItDiffersFromPrimary() {
        assertEquals(
            "https://images.example/original.jpg",
            catalogPosterFallbackUrl(
                imageUrl = "https://images.example/custom.jpg",
                fallbackImageUrl = "https://images.example/original.jpg",
            ),
        )
        assertNull(
            catalogPosterFallbackUrl(
                imageUrl = "https://images.example/poster.jpg",
                fallbackImageUrl = "https://images.example/poster.jpg",
            ),
        )
        assertNull(catalogPosterFallbackUrl("https://images.example/poster.jpg", " "))
    }

}

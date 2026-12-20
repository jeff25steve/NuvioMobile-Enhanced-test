package com.nuvio.app.features.home.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogDetailPrefetchPolicyTest {
    @Test
    fun selectsVisiblePosterNearestViewportCentre() {
        val selected = selectCatalogDetailPrefetchIndex(
            visibleItems = listOf(
                CatalogDetailPrefetchPosition(index = 0, offset = -20, size = 80),
                CatalogDetailPrefetchPosition(index = 1, offset = 70, size = 80),
                CatalogDetailPrefetchPosition(index = 2, offset = 160, size = 80),
            ),
            viewportStartOffset = 0,
            viewportEndOffset = 180,
            itemCount = 3,
        )
        assertEquals(1, selected)
    }

    @Test
    fun ignoresPositionsOutsideCurrentItemListAndZeroSizedEntries() {
        val selected = selectCatalogDetailPrefetchIndex(
            visibleItems = listOf(
                CatalogDetailPrefetchPosition(index = -1, offset = 0, size = 80),
                CatalogDetailPrefetchPosition(index = 8, offset = 80, size = 80),
                CatalogDetailPrefetchPosition(index = 1, offset = 90, size = 0),
                CatalogDetailPrefetchPosition(index = 0, offset = 10, size = 80),
            ),
            viewportStartOffset = 0,
            viewportEndOffset = 100,
            itemCount = 2,
        )
        assertEquals(0, selected)
    }

    @Test
    fun keepsFirstVisibleItemWhenTwoItemsAreEquallyCloseToCentre() {
        val selected = selectCatalogDetailPrefetchIndex(
            visibleItems = listOf(
                CatalogDetailPrefetchPosition(index = 4, offset = 0, size = 40),
                CatalogDetailPrefetchPosition(index = 5, offset = 60, size = 40),
            ),
            viewportStartOffset = 0,
            viewportEndOffset = 100,
            itemCount = 6,
        )
        assertEquals(4, selected)
    }

    @Test
    fun returnsNoCandidateForEmptyItemsOrInvalidViewportBounds() {
        assertNull(
            selectCatalogDetailPrefetchIndex(
                visibleItems = emptyList(),
                viewportStartOffset = 0,
                viewportEndOffset = 100,
                itemCount = 5,
            ),
        )
        assertNull(
            selectCatalogDetailPrefetchIndex(
                visibleItems = listOf(CatalogDetailPrefetchPosition(0, 0, 40)),
                viewportStartOffset = 100,
                viewportEndOffset = 100,
                itemCount = 1,
            ),
        )
        assertNull(
            selectCatalogDetailPrefetchIndex(
                visibleItems = listOf(CatalogDetailPrefetchPosition(0, 0, 40)),
                viewportStartOffset = 0,
                viewportEndOffset = 100,
                itemCount = 0,
            ),
        )
    }

    @Test
    fun usesSafePixelDistanceArithmeticNearIntegerLimits() {
        val selected = selectCatalogDetailPrefetchIndex(
            visibleItems = listOf(
                CatalogDetailPrefetchPosition(index = 0, offset = Int.MIN_VALUE, size = 1),
                CatalogDetailPrefetchPosition(index = 1, offset = Int.MAX_VALUE - 100, size = 100),
            ),
            viewportStartOffset = Int.MAX_VALUE - 100,
            viewportEndOffset = Int.MAX_VALUE,
            itemCount = 2,
        )
        assertEquals(1, selected)
    }
}

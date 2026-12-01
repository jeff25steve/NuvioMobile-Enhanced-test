package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibrarySavedFiltersTest {
    @Test
    fun clearingFiltersPreservesLayoutSortAndDestination() {
        val original = LibraryDisplaySettingsUiState(
            layoutMode = LibraryLayoutMode.VERTICAL,
            sortOption = LibrarySortOption.TITLE_DESC,
            viewMode = LibraryViewMode.Downloaded,
            selectedSectionKey = "watchlist",
            selectedType = "series",
        )
        assertEquals(
            original.copy(selectedSectionKey = null, selectedType = null),
            clearLibrarySavedFilterSettings(original),
        )
    }

    @Test
    fun clearActionAppearsOnlyWhenAnySavedFilterIsActive() {
        assertEquals(false, libraryHasActiveSavedFilters(null, null, null, null, LibraryWatchedFilter.ALL))
        assertEquals(true, libraryHasActiveSavedFilters("watchlist", null, null, null, LibraryWatchedFilter.ALL))
        assertEquals(true, libraryHasActiveSavedFilters(null, null, "Drama", "2024", LibraryWatchedFilter.UNWATCHED))
    }
}

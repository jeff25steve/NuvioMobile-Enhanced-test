package com.nuvio.app.features.settings

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.library.LibraryVerticalProjection
import com.nuvio.app.features.library.LibraryWatchedFilter
import com.nuvio.app.features.library.buildLibraryVerticalProjection
import com.nuvio.app.features.library.toLibraryItem

/**
 * Project only deterministic Studio items into the same Saved-list/filter pipeline as production.
 * The fixture IDs are deliberately isolated from all live library and tracking state.
 */
internal fun buildLibraryStudioSavedProjection(
    items: List<MetaPreview>,
    selectedSectionKey: String?,
    selectedType: String?,
    sortOption: LibrarySortOption,
    selectedGenre: String?,
    selectedYear: String?,
    watchedFilter: LibraryWatchedFilter,
    watchedIds: Set<String>,
    searchQuery: String = "",
): LibraryVerticalProjection {
    val libraryItems = items.mapIndexed { index, item ->
        item.toLibraryItem(savedAtEpochMs = (items.size - index).toLong())
    }
    val watchlistIds = setOf(
        "studio-saved-john-wick",
        "studio-saved-dune-part-two",
        "studio-saved-severance",
    )
    val sections = listOf(
        LibrarySection(
            type = "watchlist",
            displayTitle = "Watchlist",
            items = libraryItems.filter { item -> item.id in watchlistIds },
        ),
        LibrarySection(
            type = "favorites",
            displayTitle = "Favorites",
            items = libraryItems.filterNot { item -> item.id in watchlistIds },
        ),
    )
    return buildLibraryVerticalProjection(
        sections = sections,
        sourceMode = LibrarySourceMode.TRAKT,
        selectedSectionKey = selectedSectionKey,
        selectedType = selectedType,
        sortOption = sortOption,
        selectedGenre = selectedGenre,
        selectedYear = selectedYear,
        watchedFilter = watchedFilter,
        isWatched = { item -> item.id in watchedIds },
        searchQuery = searchQuery,
    )
}

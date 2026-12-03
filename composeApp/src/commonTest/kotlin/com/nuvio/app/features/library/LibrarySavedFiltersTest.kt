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

    @Test
    fun savedSearchMatchesTitlesCaseInsensitivelyAndPreservesSectionOrder() {
        val dune = savedMovie("dune", "Dune")
        val arrival = savedMovie("arrival", "Arrival")
        val severance = savedSeries("severance", "Severance")
        val movies = LibrarySection("movies", "Movies", listOf(dune, arrival))
        val shows = LibrarySection("shows", "Shows", listOf(severance))

        assertEquals(
            listOf(
                movies.copy(items = listOf(dune)),
                shows.copy(items = listOf(severance)),
            ),
            filterLibrarySectionsByQuery(listOf(movies, shows), "  E "),
        )
    }

    @Test
    fun blankSavedSearchKeepsEverySectionAndItsOriginalItems() {
        val dune = savedMovie("dune", "Dune")
        val movies = LibrarySection("movies", "Movies", listOf(dune))

        assertEquals(listOf(movies), filterLibrarySectionsByQuery(listOf(movies), "   "))
    }

    @Test
    fun verticalProjectionCombinesTitleSearchWithExistingFacets() {
        val dune = savedMovie("dune", "Dune").copy(
            releaseInfo = "2024",
            genres = listOf("Science Fiction"),
        )
        val arrival = savedMovie("arrival", "Arrival").copy(
            releaseInfo = "2016",
            genres = listOf("Drama"),
        )
        val section = LibrarySection("movies", "Movies", listOf(dune, arrival))

        val projection = buildLibraryVerticalProjection(
            sections = listOf(section),
            sourceMode = LibrarySourceMode.LOCAL,
            selectedSectionKey = null,
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = "Science Fiction",
            searchQuery = "dune",
        )

        assertEquals(listOf("Dune"), projection.entries.map { it.item.name })
    }

    @Test
    fun savedSearchCountsAsAnActiveFilterForTheClearAction() {
        assertEquals(
            true,
            libraryHasActiveSavedFilters(
                selectedSectionKey = null,
                selectedType = null,
                selectedGenre = null,
                selectedYear = null,
                watchedFilter = LibraryWatchedFilter.ALL,
                searchQuery = "Dune",
            ),
        )
    }

    private fun savedMovie(id: String, name: String) = LibraryItem(
        id = id,
        type = "movie",
        name = name,
        savedAtEpochMs = 1L,
    )

    private fun savedSeries(id: String, name: String) = LibraryItem(
        id = id,
        type = "series",
        name = name,
        savedAtEpochMs = 1L,
    )

}

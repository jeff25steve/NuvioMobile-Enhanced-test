package com.nuvio.app.features.settings

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.library.LibraryWatchedFilter
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryStudioSavedPreviewTest {
    @Test
    fun savedPreviewSelectionChangesTheProjectedRemoteList() {
        val projection = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "favorites",
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = null,
            selectedYear = null,
            watchedFilter = LibraryWatchedFilter.ALL,
            watchedIds = emptySet(),
        )

        assertEquals("favorites", projection.selectedSectionKey)
        assertEquals(listOf("studio-saved-blade-runner", "studio-saved-foundation", "studio-saved-silo"), projection.entries.map { it.item.id })
    }

    @Test
    fun savedPreviewTypeGenreAndYearFiltersChangeVisiblePosters() {
        val projection = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "watchlist",
            selectedType = "movie",
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = "Science Fiction",
            selectedYear = "2024",
            watchedFilter = LibraryWatchedFilter.ALL,
            watchedIds = emptySet(),
        )

        assertEquals(listOf("studio-saved-dune"), projection.entries.map { it.item.id })
    }

    @Test
    fun savedPreviewWatchedFilterUsesOnlyLocalFixtureState() {
        val watched = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "watchlist",
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = null,
            selectedYear = null,
            watchedFilter = LibraryWatchedFilter.WATCHED,
            watchedIds = setOf("studio-saved-arrival", "studio-saved-severance"),
        )
        val unwatched = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "watchlist",
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = null,
            selectedYear = null,
            watchedFilter = LibraryWatchedFilter.UNWATCHED,
            watchedIds = setOf("studio-saved-arrival", "studio-saved-severance"),
        )

        assertEquals(listOf("studio-saved-arrival", "studio-saved-severance"), watched.entries.map { it.item.id })
        assertEquals(listOf("studio-saved-dune"), unwatched.entries.map { it.item.id })
    }


    @Test
    fun savedPreviewSearchFiltersOnlyItsLocalFixtureProjection() {
        val projection = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "watchlist",
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = null,
            selectedYear = null,
            watchedFilter = LibraryWatchedFilter.ALL,
            watchedIds = emptySet(),
            searchQuery = "dUne",
        )

        assertEquals(listOf("studio-saved-dune"), projection.entries.map { it.item.id })
    }

    private fun fixtureItems() = listOf(
        MetaPreview("studio-saved-arrival", "movie", "Arrival", releaseInfo = "2016", genres = listOf("Drama", "Science Fiction")),
        MetaPreview("studio-saved-dune", "movie", "Dune", releaseInfo = "2024", genres = listOf("Science Fiction", "Adventure")),
        MetaPreview("studio-saved-blade-runner", "movie", "Blade Runner 2049", releaseInfo = "2017", genres = listOf("Science Fiction", "Drama")),
        MetaPreview("studio-saved-severance", "series", "Severance", releaseInfo = "2022", genres = listOf("Drama", "Science Fiction")),
        MetaPreview("studio-saved-silo", "series", "Silo", releaseInfo = "2023", genres = listOf("Drama", "Science Fiction")),
        MetaPreview("studio-saved-foundation", "series", "Foundation", releaseInfo = "2021", genres = listOf("Drama", "Science Fiction")),
    )
}

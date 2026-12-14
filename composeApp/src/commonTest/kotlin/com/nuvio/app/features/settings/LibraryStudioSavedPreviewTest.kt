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
        assertEquals(
            setOf(
                "studio-saved-avatar-fire-and-ash",
                "studio-saved-thunderbolts",
                "studio-saved-superman-and-lois",
                "studio-saved-defenders",
                "studio-saved-the-boys",
                "studio-saved-silo",
                "studio-saved-foundation",
            ),
            projection.entries.map { it.item.id }.toSet(),
        )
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

        assertEquals(listOf("studio-saved-dune-part-two"), projection.entries.map { it.item.id })
    }

    @Test
    fun savedPreviewWatchedFilterUsesOnlyLocalFixtureState() {
        val watchedIds = setOf("studio-saved-john-wick", "studio-saved-severance")
        val watched = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "watchlist",
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = null,
            selectedYear = null,
            watchedFilter = LibraryWatchedFilter.WATCHED,
            watchedIds = watchedIds,
        )
        val unwatched = buildLibraryStudioSavedProjection(
            items = fixtureItems(),
            selectedSectionKey = "watchlist",
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = null,
            selectedYear = null,
            watchedFilter = LibraryWatchedFilter.UNWATCHED,
            watchedIds = watchedIds,
        )

        assertEquals(
            setOf("studio-saved-john-wick", "studio-saved-severance"),
            watched.entries.map { it.item.id }.toSet(),
        )
        assertEquals(listOf("studio-saved-dune-part-two"), unwatched.entries.map { it.item.id })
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

        assertEquals(listOf("studio-saved-dune-part-two"), projection.entries.map { it.item.id })
    }

    // Keep the projection fixture identical to the visible Library Studio shelves so
    // filter, watch-state and search tests cannot silently drift onto retired poster IDs.
    private fun fixtureItems() = listOf(
        MetaPreview("studio-saved-john-wick", "movie", "John Wick: Chapter 4", releaseInfo = "2023", genres = listOf("Action", "Thriller")),
        MetaPreview("studio-saved-avatar-fire-and-ash", "movie", "Avatar: Fire and Ash", releaseInfo = "2025", genres = listOf("Science Fiction", "Adventure")),
        MetaPreview("studio-saved-thunderbolts", "movie", "Thunderbolts*", releaseInfo = "2025", genres = listOf("Action", "Adventure")),
        MetaPreview("studio-saved-dune-part-two", "movie", "Dune: Part Two", releaseInfo = "2024", genres = listOf("Science Fiction", "Adventure")),
        MetaPreview("studio-saved-superman-and-lois", "series", "Superman & Lois", releaseInfo = "2021–2024", genres = listOf("Action", "Drama")),
        MetaPreview("studio-saved-defenders", "series", "Marvel's The Defenders", releaseInfo = "2017", genres = listOf("Action", "Drama")),
        MetaPreview("studio-saved-the-boys", "series", "The Boys", releaseInfo = "2019–2026", genres = listOf("Action", "Drama")),
        MetaPreview("studio-saved-severance", "series", "Severance", releaseInfo = "2022–2025", genres = listOf("Drama", "Science Fiction")),
        MetaPreview("studio-saved-silo", "series", "Silo", releaseInfo = "2023", genres = listOf("Drama", "Science Fiction")),
        MetaPreview("studio-saved-foundation", "series", "Foundation", releaseInfo = "2021", genres = listOf("Drama", "Science Fiction")),
    )
}

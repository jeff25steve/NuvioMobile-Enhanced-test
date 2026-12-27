package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryGenreFacetTest {
    private fun item(id: String, year: String, genres: List<String>, type: String = "movie") =
        LibraryItem(id = id, type = type, name = id, releaseInfo = year, genres = genres, savedAtEpochMs = 1L)

    @Test
    fun genreCountsMatchDistinctTitlesRatherThanProviderLabelOccurrences() {
        val first = item("a", "2024", listOf(" Drama ", "drama", "Drama", "Sci-Fi"))
        val second = item("b", "2024", listOf("DRAMA", "Sci-Fi", " "))
        val series = item("c", "2024", listOf("Drama", "Crime"), type = "series")
        val projection = buildLibraryVerticalProjection(
            sections = listOf(
                LibrarySection("one", "One", listOf(first, second, series)),
                LibrarySection("two", "Two", listOf(first)),
            ),
            sourceMode = LibrarySourceMode.LOCAL,
            selectedSectionKey = null,
            selectedType = "movie",
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = "DRAMA",
        )
        assertEquals(listOf(LibraryFilterOption("Drama", 2), LibraryFilterOption("Sci-Fi", 2)),
            projection.availableGenres)
        assertEquals("Drama", projection.selectedGenre)
        assertEquals(listOf("a", "b"), projection.entries.map { it.item.id })
        assertEquals(mapOf("movie" to 2, "series" to 1), projection.typeCounts)
    }

    @Test
    fun selectedGenreUsesVisibleOptionSpellingAfterYearChanges() {
        val projection = buildLibraryVerticalProjection(
            sections = listOf(LibrarySection("one", "One", listOf(
                item("older", "2020", listOf("Drama")),
                item("newer", "2024", listOf("DRAMA", "drama")),
            ))),
            sourceMode = LibrarySourceMode.LOCAL,
            selectedSectionKey = null,
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = "drama",
            selectedYear = "2024",
        )
        assertEquals(listOf(LibraryFilterOption("DRAMA", 1)), projection.availableGenres)
        assertEquals("DRAMA", projection.selectedGenre)
        assertEquals(listOf("newer"), projection.entries.map { it.item.id })
        assertEquals(listOf(LibraryFilterOption("2024", 1), LibraryFilterOption("2020", 1)),
            projection.availableYears)
    }
}

package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LibraryFacetCorpusTest {
    private fun item(
        id: String,
        type: String,
        name: String,
        year: String? = null,
        genres: List<String> = emptyList(),
        category: String? = null,
        savedAt: Long = 1L,
    ) = LibraryItem(
        id, type, name, releaseInfo = year, genres = genres,
        mediaCategory = category, savedAtEpochMs = savedAt,
    )

    @Test fun firstWinnerAndAllFacetCountsStayExactAcrossChanges() {
        val first = item("same", "Movie", "First", "2024–2026", listOf(" Drama ", "DRAMA", ""))
        val duplicate = item(" same ", "movie", "Later", "2025", listOf("Comedy"))
        val anime = item("anime", "series", "Anime", "2025", listOf("drama", "Sci-Fi"), "anime")
        val film = item("film", "movie", "Film", "2025", listOf("Comedy", "Drama"))
        val blankType = item("opaque", "", "Unknown", genres = listOf("Drama"))
        val firstSection = LibrarySection("one", "One", listOf(first, anime))
        val secondSection = LibrarySection("two", "Two", listOf(duplicate, film, blankType))
        val sections = listOf(firstSection, secondSection)
        val corpus = LibraryFacetCorpus(sections, LibrarySourceMode.LOCAL, null)

        val watchedChecks = mutableListOf<LibraryItem>()
        val filtered = corpus.project(
            selectedType = " Movie ",
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = "drama",
            selectedYear = "2025",
            watchedFilter = LibraryWatchedFilter.WATCHED,
            isWatched = { watchedChecks += it; true },
            searchQuery = "film",
        )
        assertEquals(listOf("movie", "anime"), filtered.availableTypes)
        assertEquals(listOf("Comedy", "Drama"), filtered.availableGenres.map { it.key })
        assertEquals(listOf(1, 1), filtered.availableGenres.map { it.count })
        assertEquals("Drama", filtered.selectedGenre)
        assertEquals(listOf("2025", "2024"), filtered.availableYears.map { it.key })
        assertEquals(listOf(1, 1), filtered.availableYears.map { it.count })
        assertEquals(listOf("anime", "movie"), filtered.typeCounts.keys.toList())
        assertEquals(mapOf("anime" to 1, "movie" to 1), filtered.typeCounts)
        assertEquals(2, filtered.allTypesCount)
        assertEquals(listOf(film), watchedChecks)
        assertSame(film, filtered.entries.single().item)
        assertSame(secondSection, filtered.entries.single().section)

        val all = corpus.project(null, LibrarySortOption.TITLE_ASC)
        assertSame(filtered.availableSections, all.availableSections)
        assertEquals(4, all.entries.size)
        assertSame(first, all.entries.single { it.item.id == "same" }.item)
        assertSame(firstSection, all.entries.single { it.item.id == "same" }.section)
        assertEquals(1, all.typeCounts[""])
        assertEquals(4, all.allTypesCount)
        assertEquals(listOf(first, anime, duplicate, film, blankType), all.availableSections.first().items)
    }

    @Test fun sourceIdentitySectionAndModeChangeReplacePreparedCorpusEvenWhenValuesMatch() {
        val oldItem = item("id", "movie", "Title", "2021")
        val replacement = oldItem.copy()
        val one = listOf(LibrarySection("a", "A", listOf(oldItem)))
        val sameValues = listOf(LibrarySection("a", "A", listOf(replacement)))
        assertEquals(one, sameValues)
        val slot = LibraryFacetCorpusSlot()
        val first = assertNotNull(slot.forSource(one, LibrarySourceMode.LOCAL, null, true))
        val initialStamp = slot.stamp
        assertSame(first, slot.forSource(one, LibrarySourceMode.LOCAL, null, true))
        assertSame(initialStamp, slot.stamp)
        val next = assertNotNull(slot.forSource(sameValues, LibrarySourceMode.LOCAL, null, true))
        assertNotSame(first, next)
        assertNotSame(initialStamp, slot.stamp)
        assertSame(replacement, next.project(null, LibrarySortOption.TITLE_ASC).entries.single().item)
        assertNotSame(next, slot.forSource(sameValues, LibrarySourceMode.LOCAL, "a", true))
        val local = slot.forSource(sameValues, LibrarySourceMode.LOCAL, "a", true)
        assertNotSame(local, slot.forSource(sameValues, LibrarySourceMode.TRAKT, "a", true))
    }

    @Test fun disabledOversizedAndNewOwnerSlotsRetainNoPriorCorpus() {
        val row = item("id", "movie", "Title", "2021")
        val one = listOf(LibrarySection("a", "A", listOf(row)))
        val slot = LibraryFacetCorpusSlot(maxRetainedRows = 1)
        val first = assertNotNull(slot.forSource(one, LibrarySourceMode.LOCAL, null, true))
        assertNull(slot.forSource(one, LibrarySourceMode.LOCAL, null, false))
        val enabledAgain = assertNotNull(slot.forSource(one, LibrarySourceMode.LOCAL, null, true))
        assertNotSame(first, enabledAgain)
        val oversized = listOf(LibrarySection("a", "A", listOf(row, row.copy(id = "other"))))
        assertNull(slot.forSource(oversized, LibrarySourceMode.LOCAL, null, true))
        // Local All is flattened even when a small section is selected.
        val mixed = one + LibrarySection("b", "B", listOf(row.copy(id = "other")))
        assertNull(slot.forSource(mixed, LibrarySourceMode.LOCAL, "a", true))
        assertNotNull(slot.forSource(mixed, LibrarySourceMode.TRAKT, "a", true))
        assertNull(slot.forSource(oversized, LibrarySourceMode.LOCAL, null, true))
        val oversizedStamp = slot.stamp
        assertNull(slot.forSource(oversized, LibrarySourceMode.LOCAL, null, true))
        assertSame(oversizedStamp, slot.stamp)
        val freshOwner = LibraryFacetCorpusSlot()
        assertNotSame(enabledAgain, freshOwner.forSource(one, LibrarySourceMode.LOCAL, null, true))
        // The oversized fallback still has complete projection semantics.
        assertEquals(2, buildLibraryVerticalProjection(oversized, LibrarySourceMode.LOCAL, null, null, LibrarySortOption.DEFAULT).entries.size)
    }

    @Test fun selectiveFirstProjectionSortsAndChecksWatchedOnlyForEligibleTitles() {
        val rows = List(1_000) { index ->
            item("id$index", if (index % 2 == 0) "movie" else "series", "Title $index", "2025",
                genres = listOf("Drama"), savedAt = index.toLong())
        }
        val sections = listOf(LibrarySection("a", "A", rows))
        val corpus = LibraryFacetCorpus(sections, LibrarySourceMode.TRAKT, "a")
        var rankLookups = 0
        val ranks = object : Map<String, Int> by emptyMap() {
            override fun get(key: String): Int? {
                rankLookups++
                return null
            }
        }
        var watchedChecks = 0
        val result = corpus.project(
            selectedType = "movie",
            sortOption = LibrarySortOption.ADDED_DESC,
            providerOrders = mapOf("a" to ranks),
            selectedGenre = "Drama",
            selectedYear = "2025",
            watchedFilter = LibraryWatchedFilter.WATCHED,
            isWatched = { watchedChecks++; it.id == "id998" },
            searchQuery = "Title 998",
        )
        assertEquals(1, watchedChecks)
        // Sorting a single row does not need a rank at all.
        assertTrue(rankLookups <= 1)
        assertEquals(listOf("id998"), result.entries.map { it.item.id })
        val next = corpus.project("series", LibrarySortOption.TITLE_ASC, searchQuery = "Title 999")
        assertEquals(listOf("id999"), next.entries.map { it.item.id })
    }
}

package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryMetadataHydrationTest {
    private val movieA = item("a")
    private val movieB = item("b")
    private val movieC = item("c")

    @Test
    fun horizontalHydrationIncludesOnlyVisiblePostersWithinVisibleSections() {
        val movieItems = (1..24).map { item("movie-$it") }
        val sections = listOf(
            LibrarySection("movies", "Movies", movieItems),
            LibrarySection("series", "Series", listOf(item("show-1", "series"))),
        )
        val visiblePosterKeys = mapOf(
            "movies" to setOf(
                librarySectionItemKey("movies", movieItems[1]),
                librarySectionItemKey("movies", movieItems[4]),
                // Outside the first 18 rendered preview items; it must not be hydrated.
                librarySectionItemKey("movies", movieItems[23]),
            ),
            "series" to setOf(librarySectionItemKey("series", item("show-1", "series"))),
        )

        val visible = libraryVisibleMetadataItems(
            layoutMode = LibraryLayoutMode.HORIZONTAL,
            visibleItemKeys = setOf("library-horizontal:movies"),
            columns = 3,
            sections = sections,
            projection = projection(emptyList()),
            horizontalVisibleItemKeys = visiblePosterKeys,
            previewLimit = 18,
        )

        assertEquals(listOf("movie-2", "movie-5"), visible.map { it.id })
    }

    @Test
    fun verticalHydrationIncludesOnlyCellsInVisibleRows() {
        val entries = listOf(movieA, movieB, movieC, item("d")).map { item ->
            LibraryVerticalEntry(item, LibrarySection("movies", "Movies", listOf(item)))
        }
        val visible = libraryVisibleMetadataItems(
            layoutMode = LibraryLayoutMode.VERTICAL,
            visibleItemKeys = setOf("library-vertical:movie:c"),
            columns = 2,
            sections = emptyList(),
            projection = projection(entries),
        )

        assertEquals(listOf("c", "d"), visible.map { it.id })
    }

    @Test
    fun projectionIndexesProvideStableKeysForBothGridAndListLayouts() {
        val entries = listOf(movieA, movieB, movieC).map { item ->
            LibraryVerticalEntry(item, LibrarySection("movies", "Movies", listOf(item)))
        }
        val indexes = libraryProjectionEntryIndexByLazyKey(projection(entries))

        assertEquals(0, indexes["library-vertical:movie:a"])
        assertEquals(1, indexes["library-vertical:movie:b"])
        assertEquals(2, indexes["library-list:movie:c"])
    }

    @Test
    fun failedMetadataRequestsCanBeRetriedAfterTheirItemsLeaveAndReenterTheViewport() {
        val requestedKeys = mutableSetOf(
            movieA.libraryReleaseInfoKey(),
            movieB.libraryReleaseInfoKey(),
        )

        retainVisibleMetadataRequestKeys(requestedKeys, listOf(movieB))

        assertEquals(setOf(movieB.libraryReleaseInfoKey()), requestedKeys)

        retainVisibleMetadataRequestKeys(requestedKeys, emptyList())

        assertEquals(emptySet(), requestedKeys)
    }

    @Test
    fun listHydrationIncludesOnlyVisibleRows() {
        val entries = listOf(movieA, movieB, movieC).map { item ->
            LibraryVerticalEntry(item, LibrarySection("movies", "Movies", listOf(item)))
        }
        val visible = libraryVisibleMetadataItems(
            layoutMode = LibraryLayoutMode.LIST,
            visibleItemKeys = setOf("library-list:movie:b"),
            columns = 1,
            sections = emptyList(),
            projection = projection(entries),
        )

        assertEquals(listOf("b"), visible.map { it.id })
    }

    private fun projection(entries: List<LibraryVerticalEntry>) = LibraryVerticalProjection(
        availableSections = emptyList(),
        selectedSectionKey = null,
        availableTypes = listOf("movie"),
        selectedType = null,
        entries = entries,
    )

    private fun item(id: String, type: String = "movie") =
        LibraryItem(id, type, id, savedAtEpochMs = 1L)
}

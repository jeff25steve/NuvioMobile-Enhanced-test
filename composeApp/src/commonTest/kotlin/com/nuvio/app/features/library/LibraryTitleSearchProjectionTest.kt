package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LibraryTitleSearchProjectionTest {
    private fun item(id: String, name: String, release: String? = null, type: String = "movie", saved: Long = 0L) =
        LibraryItem(id, type, name, releaseInfo = release, savedAtEpochMs = saved)

    @Test
    fun horizontalSectionsPreserveIdentityAndGlobalTitlePriority() {
        val accented = item("a", "Amélie")
        val ascii = item("b", "Amelie returns")
        val year = item("year", "Dune", "2021")
        val literal = item("literal", "Dune 2021", "2020")
        val sections = listOf(
            LibrarySection("one", "One", listOf(accented, year)),
            LibrarySection("two", "Two", listOf(ascii, literal)),
        )
        assertSame(sections, filterLibrarySectionsByQuery(sections, " "))
        val folded = filterLibrarySectionsByQuery(sections, "amelie")
        assertEquals(listOf("one", "two"), folded.map { it.type })
        assertSame(accented, folded[0].items.single())
        assertSame(ascii, folded[1].items.single())
        val title = filterLibrarySectionsByQuery(sections, "Dune 2021")
        assertEquals(listOf("two"), title.map { it.type })
        assertSame(literal, title.single().items.single())
        assertSame(year, filterLibrarySectionsByQuery(sections.take(1), "Dune (2021)").single().items.single())
    }

    @Test
    fun coldAndPreparedVerticalProjectionAgreeAcrossSortsSourcesAndWatchedFilters() {
        val sections = listOf(
            LibrarySection("watchlist", "Watchlist", listOf(
                item("a", "Amélie", "2001", saved = 4L),
                item("b", "Amelie Returns", "2021", saved = 6L),
                item("c", "Dune", "2021", saved = 3L),
                item("d", "Dune 2021", "2020", saved = 1L),
                item("e", "Spider-Man", "2002", saved = 5L),
                item("f", "Blade Runner 2049", "2017", saved = 2L),
                item("g", "Blade Runner", "2049", saved = 7L),
            )),
            LibrarySection("other", "Other", listOf(item("h", "Dune", "1984", saved = 8L))),
        )
        val watched: (LibraryItem) -> Boolean = { it.id in setOf("a", "c", "f") }
        val queries = listOf("", "amelie", "spider man", "Dune 2021", "Dune (2021)", "Blade Runner 2049", "Dune 1984")
        for (source in LibrarySourceMode.entries) for (sort in LibrarySortOption.entries) {
            fun build(query: String, filter: LibraryWatchedFilter) = buildLibraryVerticalProjection(
                sections = sections,
                sourceMode = source,
                selectedSectionKey = null,
                selectedType = null,
                sortOption = sort,
                watchedFilter = filter,
                isWatched = watched,
                searchQuery = query,
            )
            val reuse = LibraryVerticalProjectionReuse { query, filter, _ -> build(query, filter) }
            val full = reuse.project("", LibraryWatchedFilter.ALL, watched)
            assertSame(full, reuse.project(" ", LibraryWatchedFilter.ALL, watched))
            for (query in queries) for (filter in LibraryWatchedFilter.entries) {
                assertEquals(build(query, filter), reuse.project(query, filter, watched),
                    "source=$source sort=$sort query=$query filter=$filter")
            }
        }
        val watchedYear = buildLibraryVerticalProjection(
            sections = sections, sourceMode = LibrarySourceMode.LOCAL,
            selectedSectionKey = null, selectedType = null, sortOption = LibrarySortOption.TITLE_ASC,
            watchedFilter = LibraryWatchedFilter.WATCHED, isWatched = watched, searchQuery = "Dune 2021",
        )
        assertEquals(listOf("c"), watchedYear.entries.map { it.item.id })
    }

    @Test
    fun ordinaryQueriesDoNotExpandWatchedCheckWorkOrRebuildFacets() {
        val sections = listOf(LibrarySection("watchlist", "Watchlist", List(1_000) { index ->
            item("movie-$index", "Title $index", "2024", saved = index.toLong())
        }))
        var builds = 0
        val reuse = LibraryVerticalProjectionReuse { query, filter, watched ->
            builds++
            buildLibraryVerticalProjection(
                sections = sections, sourceMode = LibrarySourceMode.LOCAL,
                selectedSectionKey = null, selectedType = null, sortOption = LibrarySortOption.TITLE_ASC,
                watchedFilter = filter, isWatched = watched, searchQuery = query,
            )
        }
        reuse.project("", LibraryWatchedFilter.ALL) { error("Unnecessary watched read") }
        var watchedChecks = 0
        val result = reuse.project("Title 99", LibraryWatchedFilter.WATCHED) {
            watchedChecks++
            it.id == "movie-99"
        }
        assertEquals(1, builds)
        assertEquals(11, watchedChecks)
        assertEquals(listOf("movie-99"), result.entries.map { it.item.id })
        assertTrue(reuse.project("title 2024", LibraryWatchedFilter.ALL) { error("Unnecessary watched read") }.entries.isNotEmpty())
    }
}

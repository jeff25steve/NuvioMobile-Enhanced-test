package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryPreparedProjectionTest {
    @Test
    fun `prepared facets give identical results for query and watched restrictions across all sorts and sources`() {
        val first = LibraryItem("a", "movie", "The Arrival", releaseInfo = "2016", genres = listOf(" Drama ", "Drama"), savedAtEpochMs = 7L)
        val items = listOf(
            first,
            LibraryItem("b", "movie", "Arrival", releaseInfo = "2024–2026", genres = listOf("drama", "Science Fiction"), savedAtEpochMs = 7L),
            LibraryItem("a", "series", "The Arrival", mediaCategory = "anime", genres = listOf("Drama"), savedAtEpochMs = 9L),
            LibraryItem("c", "movie", "", releaseInfo = "unknown", savedAtEpochMs = 3L),
            LibraryItem("d", "series", "Night", releaseInfo = "2024", listRanks = mapOf("watchlist" to 0), savedAtEpochMs = 8L),
            first.copy(name = "Later duplicate"),
        )
        val sections = listOf(
            LibrarySection("watchlist", "Watchlist", items),
            LibrarySection("other", "Other", listOf(first.copy(name = "Other section"), items[2])),
        )
        val orders = mapOf("watchlist" to mapOf("movie:b" to 0, "series:a" to 1, "movie:a" to 1))
        val watched: (LibraryItem) -> Boolean = { it.id == "a" || it.id == "d" }
        for (source in LibrarySourceMode.entries) {
            for (sort in LibrarySortOption.entries) {
                for (section in listOf(null, "watchlist", "other", "missing")) {
                    for ((type, genre, year) in listOf(
                        Triple(null, null, null),
                        Triple("movie", "drama", "2024"),
                        Triple("anime", "Drama", null),
                        Triple("missing", "unknown", "unknown"),
                    )) {
                        fun build(query: String, filter: LibraryWatchedFilter) = buildLibraryVerticalProjection(
                            sections = sections,
                            sourceMode = source,
                            selectedSectionKey = section,
                            selectedType = type,
                            sortOption = sort,
                            providerOrders = orders,
                            selectedGenre = genre,
                            selectedYear = year,
                            watchedFilter = filter,
                            isWatched = watched,
                            searchQuery = query,
                        )
                        val reuse = LibraryVerticalProjectionReuse { query, filter, _ -> build(query, filter) }
                        val prepared = reuse.project("", LibraryWatchedFilter.ALL, watched)
                        assertTrue(prepared === reuse.project(" ", LibraryWatchedFilter.ALL) { error("No watched check needed") }, "Whitespace must reuse the complete projection")
                        for (query in listOf("", " aRr ", "arrival", "night", "missing")) {
                            for (filter in LibraryWatchedFilter.entries) {
                                assertEquals(
                                    build(query, filter),
                                    reuse.project(query, filter, watched),
                                    "source=$source sort=$sort section=$section type=$type genre=$genre year=$year query=$query filter=$filter",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `typing reuses facet data without further genre reads or needless watched checks`() {
        var genreReads = 0
        val genres = object : AbstractList<String>() {
            override val size = 2
            override fun get(index: Int): String {
                genreReads++
                return when (index) {
                    0 -> "Drama"
                    1 -> "Mystery"
                    else -> throw IndexOutOfBoundsException()
                }
            }
        }
        val sections = listOf(LibrarySection("watchlist", "Watchlist", List(1_000) { index ->
            LibraryItem("movie-$index", "movie", "Title $index", releaseInfo = "2024", genres = genres, savedAtEpochMs = index.toLong())
        }))
        fun build(query: String = "") = buildLibraryVerticalProjection(
            sections = sections,
            sourceMode = LibrarySourceMode.LOCAL,
            selectedSectionKey = null,
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            selectedGenre = "Drama",
            selectedYear = "2024",
            searchQuery = query,
        )
        var buildCalls = 0
        val reuse = LibraryVerticalProjectionReuse { query, filter, _ ->
            assertEquals(LibraryWatchedFilter.ALL, filter)
            buildCalls++
            build(query)
        }
        reuse.project("", LibraryWatchedFilter.ALL) { error("No watched check needed") }
        val preparationReads = genreReads
        assertTrue(preparationReads > 0)
        val queries = listOf("T", "Ti", "Tit", "Title", "Title ", "Title 9", "Title 99", "Title 999")
        val results = queries.map { query ->
            reuse.project(query, LibraryWatchedFilter.ALL) { error("No watched check needed") }
        }
        assertEquals(1, buildCalls)
        assertEquals(preparationReads, genreReads, "Search changes must not repeat facet work")
        val oracleResults = queries.map(::build)
        assertTrue(genreReads - preparationReads >= queries.size * 2_000, "The original full projection rereads at least every genre option")
        assertTrue(oracleResults == results, "Every query must match the full projection oracle")

        var watchedChecks = 0
        val watchedOnly = reuse.project("Title 99", LibraryWatchedFilter.WATCHED) {
            watchedChecks++
            it.id == "movie-99"
        }
        assertEquals(11, watchedChecks)
        assertEquals(listOf("movie-99"), watchedOnly.entries.map { it.item.id })
    }
    @Test
    fun `first selective view never forces a full projection`() {
        val sections = listOf(LibrarySection("watchlist", "Watchlist", List(100) { index ->
            LibraryItem("movie-$index", "movie", "Title $index", savedAtEpochMs = index.toLong())
        }))
        fun build(query: String, filter: LibraryWatchedFilter, isWatched: (LibraryItem) -> Boolean) = buildLibraryVerticalProjection(
            sections = sections,
            sourceMode = LibrarySourceMode.LOCAL,
            selectedSectionKey = null,
            selectedType = null,
            sortOption = LibrarySortOption.TITLE_ASC,
            watchedFilter = filter,
            isWatched = isWatched,
            searchQuery = query,
        )
        val calls = mutableListOf<Pair<String, LibraryWatchedFilter>>()
        val reuse = LibraryVerticalProjectionReuse { query, filter, isWatched ->
            calls += query to filter
            build(query, filter, isWatched)
        }
        val watched: (LibraryItem) -> Boolean = { it.id == "movie-99" }
        assertEquals(build("Title 99", LibraryWatchedFilter.ALL, watched), reuse.project("Title 99", LibraryWatchedFilter.ALL, watched))
        assertEquals(build("", LibraryWatchedFilter.WATCHED, watched), reuse.project("", LibraryWatchedFilter.WATCHED, watched))
        assertEquals(
            listOf("Title 99" to LibraryWatchedFilter.ALL, "" to LibraryWatchedFilter.WATCHED),
            calls,
        )
        val complete = reuse.project("", LibraryWatchedFilter.ALL, watched)
        assertTrue(complete === reuse.project("  ", LibraryWatchedFilter.ALL, watched), "Whitespace must reuse the complete projection")
        assertEquals(build("Title 9", LibraryWatchedFilter.WATCHED, watched), reuse.project("Title 9", LibraryWatchedFilter.WATCHED, watched))
        assertEquals(
            listOf("Title 99" to LibraryWatchedFilter.ALL, "" to LibraryWatchedFilter.WATCHED, "" to LibraryWatchedFilter.ALL),
            calls,
        )
    }
}

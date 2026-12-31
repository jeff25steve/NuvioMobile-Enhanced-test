package com.nuvio.app.features.trakt

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TraktLibraryMediaPagingTest {
    private data class Row(val type: String?, val id: String)

    private fun page(
        n: Int, pages: Int, limit: Int, rows: List<Row>,
        total: Int? = null,
    ) = TraktLibraryPage(
        rows,
        mapOf("X-Pagination-Page" to n.toString(),
            "x-pagination-page-count" to pages.toString(),
            "X-Pagination-Limit" to limit.toString()) +
            (total?.let { mapOf("X-Pagination-Item-Count" to it.toString()) } ?: emptyMap()),
    )

    @Test
    fun mixedRequestKeepsMovieFirstAndStableWithinType() = runTest {
        val calls = mutableListOf<Int>()
        val movies = listOf(Row("movie", "m1"), Row("MOVIE", "m2"))
        val shows = listOf(Row("show", "s1"), Row("show", "s2"))
        val rows = fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
            calls += n
            page(n, 1, 250, listOf(shows[0], movies[0], Row("episode", "ignored"), shows[1], movies[1]), 5)
        }
        assertEquals(movies + shows, rows)
        assertEquals(listOf(1), calls)
        assertEquals("/users/me/watchlist/movie,show/rank", traktLibraryMediaPath(null))
        assertEquals("/users/me/lists/123/items/movie,show", traktLibraryMediaPath("123"))
    }

    @Test
    fun providerClampAndShortInteriorPageDoNotTruncate() = runTest {
        val calls = mutableListOf<Int>()
        val p1 = List(250) { Row("movie", "m$it") }
        val p2 = listOf(Row("show", "s1"))
        val p3 = listOf(Row("movie", "last"))
        val rows = fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
            calls += n
            page(n, 3, 250, listOf(p1, p2, p3)[n - 1], 252)
        }
        assertEquals(p1 + p3 + p2, rows)
        assertEquals(listOf(1, 2, 3), calls.sorted())
    }

    @Test
    fun emptyDatasetAndMissingHeadersAreHandledWithoutFalseSuccess() = runTest {
        val empty = fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
            page(n, 0, 250, emptyList(), 0)
        }
        assertTrue(empty.isEmpty())
        assertFailsWith<IllegalStateException> {
            fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) {
                TraktLibraryPage(listOf(Row("movie", "unknown")), emptyMap())
            }
        }
        assertFailsWith<IllegalStateException> {
            fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
                page(n, 3, 250, if (n == 1) listOf(Row("movie", "first")) else emptyList())
            }
        }
    }

    @Test
    fun malformedConflictingAndOversizedHeadersFailClosed() = runTest {
        val first = listOf(Row("movie", "m"))
        for (headers in listOf(
            mapOf("X-Pagination-Page-Count" to "2,3"),
            mapOf("X-Pagination-Page-Count" to "-2"),
            mapOf("X-Pagination-Page-Count" to "2", "X-Pagination-Page" to "7"),
            mapOf("X-Pagination-Page-Count" to "2", "X-Pagination-Limit" to "0"),
            mapOf("X-Pagination-Page-Count" to "2", "X-Pagination-Limit" to "1001"),
            mapOf("X-Pagination-Page-Count" to "2147483647"),
        )) {
            var calls = 0
            assertFailsWith<IllegalStateException> {
                fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) {
                    calls++
                    TraktLibraryPage(first, headers)
                }
            }
            assertEquals(1, calls)
        }
    }

    @Test
    fun ownerRevocationStopsBeforeAnotherPageOrResult() = runTest {
        var current = true
        var calls = 0
        assertFailsWith<CancellationException> {
            fetchTraktLibraryMediaPages(isCurrent = { current }, typeOf = Row::type) { n ->
                calls++
                current = false
                page(n, 4, 250, listOf(Row("movie", "m")))
            }
        }
        assertEquals(1, calls)
        assertFailsWith<CancellationException> {
            fetchTraktLibraryMediaPages(isCurrent = { false }, typeOf = Row::type) { error("must not request") }
        }
    }

    @Test
    fun largeListUsesAtMostTwoPageRequestsAndKeepsSourceOrder() = runTest {
        var active = 0
        var peak = 0
        val calls = mutableListOf<Int>()
        val rows = fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
            active++
            peak = maxOf(peak, active)
            calls += n
            try {
                delay(if (n % 2 == 0) 20L else 1L)
                page(n, 9, 250, listOf(Row("show", "s$n"), Row("movie", "m$n")), 18)
            } finally { active-- }
        }
        assertEquals(2, peak)
        assertEquals((1..9).toList(), calls.sorted())
        assertEquals((1..9).map { Row("movie", "m$it") } + (1..9).map { Row("show", "s$it") }, rows)
    }

    @Test
    fun capturedAuthFenceNeverAdmitsReplacementSameProfile() = runTest {
        val auth = com.nuvio.app.features.tracking.AuthOperationGeneration()
        val captured = auth.current()
        val authority = TraktLibraryReadAuthority(mapOf("Authorization" to "synthetic"), captured) { action ->
            auth.commitIfCurrent(captured, action)
        }
        var commits = 0
        assertTrue(authority.runIfCurrent { commits++ })
        auth.advance()
        assertTrue(!authority.isCurrent())
        assertTrue(!authority.runIfCurrent { commits++ })
        assertEquals(1, commits)
        assertEquals("TraktLibraryReadAuthority", authority.toString())
    }

    @Test
    fun inconsistentCountsOrFinalItemCountDoNotPublishPartialData() = runTest {
        assertFailsWith<IllegalStateException> {
            fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
                page(n, if (n == 1) 3 else 2, 250, listOf(Row("movie", "$n")))
            }
        }
        assertFailsWith<IllegalStateException> {
            fetchTraktLibraryMediaPages(isCurrent = { true }, typeOf = Row::type) { n ->
                page(n, 1, 250, listOf(Row("movie", "$n")), 2)
            }
        }
    }
}

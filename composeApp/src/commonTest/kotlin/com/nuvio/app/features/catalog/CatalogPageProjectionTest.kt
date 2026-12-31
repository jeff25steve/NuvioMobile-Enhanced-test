package com.nuvio.app.features.catalog

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.poster.withCustomPosterUrls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class CatalogPageProjectionTest {
    private val pattern = "https://example.invalid/{type}/{shape}/{id}"
    private val otherPattern = "https://other.invalid/{imdb_id}/{shape}"
    private fun item(id: String, type: String = "movie", shape: PosterShape = PosterShape.Poster) =
        MetaPreview(id, type, "Title $id", poster = "https://original.invalid/$id", posterShape = shape)

    private fun append(
        projection: CatalogPageProjection,
        incoming: List<MetaPreview>,
        pattern: String,
        transform: (MetaPreview, String) -> MetaPreview = MetaPreview::withCustomPosterUrl,
    ): CatalogProjectedItems {
        val selected = projection.select(incoming.withCatalogStableKeys())
        val result = selected.project(pattern, transform)
        assertTrue(projection.commit(selected, result, pattern))
        return result
    }

    @Test fun samePatternOnlyResolvesNewUniqueRowsAndRetainsPrefixIdentity() {
        val projection = CatalogPageProjection()
        var visits = 0
        val transform = { value: MetaPreview, p: String ->
            visits++
            value.withCustomPosterUrl(p)
        }
        val first = append(projection, listOf(item("tt1"), item("tmdb:2", shape = PosterShape.Landscape)), pattern, transform)
        val second = append(projection, listOf(item("tt1"), item("tt3")), pattern, transform)
        assertEquals(3, visits)
        assertSame(first[0], second[0])
        assertSame(first.keyedEntries[0], second.keyedEntries[0])
        assertEquals(listOf("tt1", "tmdb:2", "tt3"), second.map { it.id })
        assertEquals(2, first.size)
    }

    @Test fun blankPatternAvoidsAllPosterTransformWorkAndRetainsPrefix() {
        val projection = CatalogPageProjection()
        var visits = 0
        val transform = { value: MetaPreview, p: String -> visits++; value.withCustomPosterUrl(p) }
        val first = append(projection, listOf(item("tt1")), "", transform)
        val second = append(projection, listOf(item("tt2")), "", transform)
        assertEquals(0, visits)
        assertSame(first[0], second[0])
        assertSame(first.keyedEntries[0], second.keyedEntries[0])
    }

    @Test fun changedPatternReprojectsExactlyExistingLegacySemanticsIncludingMissingValuesAndBlank() {
        val projection = CatalogPageProjection()
        var expected: List<MetaPreview> = emptyList()
        val rounds = listOf(
            pattern to listOf(item("tt1"), item("tmdb:2", shape = PosterShape.Landscape)),
            otherPattern to listOf(item("tt3"), item("tt1")),
            "" to listOf(item("tt4")),
            pattern to listOf(item("tt5")),
        )
        for ((p, page) in rounds) {
            expected = mergeCatalogItems(expected, page).withCustomPosterUrls(p)
            val actual = append(projection, page, p)
            assertEquals(expected, actual.toList())
            assertEquals(expected.map { it.stableKey() }, actual.keyedEntries.map { it.lazyKey })
        }
    }

    @Test fun exactTypedKeysAndFirstOccurrenceOrderStayUnchanged() {
        val projection = CatalogPageProjection()
        val first = item("same")
        val duplicate = first.copy(name = "later")
        val series = item("same", "series")
        val result = append(projection, listOf(first, duplicate, series), "")
        val next = append(projection, listOf(duplicate, item("new"), series.copy(name = "later series")), "")
        assertEquals(listOf(first, series, item("new")), next.toList())
        assertEquals(listOf("movie:same", "series:same", "movie:new"), next.keyedEntries.map { it.lazyKey })
        assertEquals(listOf(first, series), result.toList())
    }

    @Test fun unchangedDuplicatePageReusesPublishedRowsAndKeyedView() {
        val projection = CatalogPageProjection()
        val first = append(projection, listOf(item("tt1")), pattern)
        val second = append(projection, listOf(item("tt1")), pattern)
        assertSame(first, second)
        assertSame(first.keyedEntries, second.keyedEntries)
    }

    @Test fun obsoleteOrForeignSelectionCannotMutateAcceptedIndex() {
        val projection = CatalogPageProjection()
        val other = CatalogPageProjection()
        val old = projection.select(listOf(item("old")).withCatalogStableKeys())
        val winner = projection.select(listOf(item("winner")).withCatalogStableKeys())
        assertTrue(projection.commit(winner, winner.project(""), ""))
        assertFalse(projection.commit(old, old.project(""), ""))
        assertFalse(other.commit(winner, winner.project(""), ""))
        assertEquals(listOf(item("winner"), item("old")), append(projection, listOf(item("old")), "").toList())
    }

    @Test fun pagesKeepListAndIndexedKeyedSemanticsAcrossChunkBoundaries() {
        val projection = CatalogPageProjection()
        val expected = (0 until 137).map { item("tt$it") }
        var actual = append(projection, emptyList(), "")
        for (page in expected.chunked(13)) actual = append(projection, page, "")
        assertEquals(expected, actual)
        assertEquals(expected.reversed(), actual.reversed())
        assertEquals(expected.hashCode(), actual.hashCode())
        assertEquals(expected[91], actual[91])
        assertEquals(expected[130].stableKey(), actual.keyedEntries[130].lazyKey)
        assertFailsWith<IndexOutOfBoundsException> { actual[-1] }
        assertFailsWith<IndexOutOfBoundsException> { actual[actual.size] }
    }

    @Test fun longCatalogDoesLinearPosterVisitsRatherThanCumulativeResolutions() {
        val projection = CatalogPageProjection()
        var visits = 0
        val transform = { value: MetaPreview, p: String -> visits++; value.withCustomPosterUrl(p) }
        var actual = append(projection, emptyList(), pattern, transform)
        for (page in 0 until 100) {
            actual = append(projection, (0 until 100).map { item("tt${page * 100 + it}") }, pattern, transform)
        }
        assertEquals(10_000, actual.size)
        assertEquals(10_000, visits)
        assertEquals("tt9999", actual.last().id)
    }
}

package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class CollectionPrecisionTest {
    private val movie = MetaDetails("tt0133093", "movie", "The Matrix")
    private val settings = TmdbSettings()
    private fun film(entity: String, code: String, date: String, precision: Int) =
        """{"item":{"value":"Q1"},"kind":{"value":"film"},"series":{"value":"Q4"},"seriesLabel":{"value":"The Matrix"},
            "entity":{"value":"$entity"},"entityLabel":{"value":"Title $entity"},"code":{"value":"$code"},
            "release":{"value":"${date}T00:00:00Z"},"precision":{"value":"$precision"}}"""
    private val first = film("Q1", movie.id, "1999-03-31", 11)
    private fun collection(vararg rows: String) = movie.withWikiDetails(
        """{"results":{"bindings":[${rows.joinToString()}]}}""", movie.id, settings,
    ).collectionItems

    @Test fun keepsYearOnlyAndMonthOnlyFilmsWithoutInventingDates() {
        val year = film("Q2", "tt0234215", "2003-01-01", 9)
        val month = film("Q3", "tt0242653", "2003-11-01", 10)
        val items = collection(month, year, first)
        assertEquals(listOf("1999", "2003", "2003"), items.map { it.releaseInfo })
        assertEquals(listOf("1999-03-31", null, null), items.map { it.rawReleaseDate })
        val exact = film("Q2", "tt0234215", "2003-05-15", 11)
        assertEquals("2003-05-15", collection(year, exact, first).last().rawReleaseDate)
    }

    @Test fun rejectsAmbiguityAndImpossibleDates() {
        val second = film("Q2", "tt0234215", "2003-05-15", 11)
        assertTrue(collection(first, second, second.replace("Q2", "Q3")).isEmpty())
        assertTrue(collection(first, second, second.replace("tt0234215", "tt0242653")).isEmpty())
        assertTrue(collection(first, second.replace("2003-05-15", "2003-02-29")).isEmpty())
        assertTrue(collection(film("Q5", movie.id, "1999-03-31", 11), second).isEmpty())
    }

    @Test fun queryOmitsUnneededDomains() {
        val onlyFilms = settings.copy(useCredits = false, useDetails = false, useProductions = false, useNetworks = false)
        // Match complete SPARQL prefixed predicate tokens: cast billing
        // ordinal pq:P1545 is not the independent logo property wdt:P154.
        fun predicates(query: String) = Regex("""\b[a-zA-Z][a-zA-Z0-9_]*:P[0-9]+\b""")
            .findAll(query).map { it.value }.toSet()
        val query = OpenMetadata.wikiQuery(movie, movie.id, onlyFilms)
        val filmPredicates = predicates(query)
        assertTrue("wdt:P179" in filmPredicates && "?precision" in query)
        assertFalse(filmPredicates.any { it.substringAfter(':') in setOf("P161", "P272") })

        val seriesMeta = movie.copy(type = "series")
        val series = OpenMetadata.wikiQuery(seriesMeta, movie.id, settings.copy(useArtwork = false))
        val seriesPredicates = predicates(series)
        assertTrue("p:P161" in seriesPredicates && "ps:P161" in seriesPredicates)
        assertTrue("pq:P1545" in seriesPredicates)
        assertFalse(seriesPredicates.any { it.substringAfter(':') in setOf("P179", "P18", "P154") })

        val withArtwork = predicates(OpenMetadata.wikiQuery(seriesMeta, movie.id, settings.copy(useArtwork = true)))
        assertTrue(setOf("wdt:P18", "wdt:P154", "pq:P1545").all { it in withArtwork })
        assertFalse(withArtwork.any { it.substringAfter(':') == "P179" })
    }
}

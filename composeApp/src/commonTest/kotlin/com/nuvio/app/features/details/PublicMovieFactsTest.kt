package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicMovieFactsTest {
    private val movie = MetaDetails("tt0133093", "movie", "The Matrix")
    private val settings = TmdbSettings()
    private fun row(kind: String, extra: String) =
        """{"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"$kind"},$extra}"""
    private fun genre(name: String) = row("genre", """"entityLabel":{"value":"$name"}""")
    private fun duration(amount: String, unit: String) =
        row("runtime", """"runtimeAmount":{"value":"$amount"},"runtimeUnit":{"value":"$unit"}""")
    private fun release(year: String) = row("titleRelease", """"releaseYear":{"value":"$year"}""")
    private fun body(vararg rows: String) = """{"results":{"bindings":[${rows.joinToString()}]}}"""

    @Test fun exactPublicMovieFactsRecoverThreeUnavailableFieldsWithoutChangingRoute() {
        val raw = body(genre("Science fiction"), genre("Action"), genre("Action"),
            duration("2.0", "http://www.wikidata.org/entity/Q25235"), release("1999"))
        val enriched = movie.withWikiDetails(raw, movie.id, settings)
        assertEquals(movie.copy(genres = listOf("Action", "Science fiction"), runtime = "120m", releaseInfo = "1999"), enriched)
        assertEquals(enriched, movie.withWikiDetails(raw, movie.id, settings))
        assertEquals(movie, movie.withWikiDetails(raw, "tt0000000", settings))
    }

    @Test fun existingProviderFieldsAndDisabledSettingsRemainAuthoritative() {
        val raw = body(genre("Action"), duration("120", "http://www.wikidata.org/entity/Q7727"), release("1999"))
        val complete = movie.copy(genres = listOf("Thriller"), runtime = "100m", releaseInfo = "1998")
        assertEquals(complete, complete.withWikiDetails(raw, movie.id, settings))
        assertEquals(movie, movie.withWikiDetails(raw, movie.id, settings.copy(useBasicInfo = false, useDetails = false)))
        val series = movie.copy(type = "series")
        assertEquals(series.copy(genres = listOf("Action")), series.withWikiDetails(raw, series.id, settings))
    }

    @Test fun incompatibleQuantitiesOrConflictingIdentityCannotFabricateFacts() {
        val minute = "http://www.wikidata.org/entity/Q7727"
        val mismatched = body(duration("120", minute), duration("130", minute), release("1999"), release("2000"))
        assertEquals(movie, movie.withWikiDetails(mismatched, movie.id, settings))
        val bad = body(duration("NaN", minute), duration("180", "https://unrelated.invalid/Q7727"), release("123"))
        assertEquals(movie, movie.withWikiDetails(bad, movie.id, settings))
        val seconds = body(duration("7200", "http://www.wikidata.org/entity/Q11574"))
        assertEquals("120m", movie.withWikiDetails(seconds, movie.id, settings).runtime)
        val ambiguous = body(genre("Action"), genre("Thriller").replace("/Q1", "/Q2"))
        assertEquals(movie, movie.withWikiDetails(ambiguous, movie.id, settings))
    }

    @Test fun movieFactsUseExistingWikiRequestOnlyWhenNeeded() {
        val onlyFacts = settings.copy(useCredits = false, useProductions = false, useNetworks = false,
            useCollections = false, useArtwork = false, useMoreLikeThis = false)
        val missing = movie.copy(runtime = "", releaseInfo = " ")
        assertTrue(OpenMetadata.needsWiki(missing, onlyFacts.copy(useDetails = false)))
        val query = OpenMetadata.wikiQuery(missing, movie.id, onlyFacts)
        assertTrue(query.contains("wdt:P136"))
        assertTrue(query.contains("p:P2047"))
        assertTrue(query.contains("p:P577"))
        assertTrue(query.contains("wikibase:quantityUnit"))
        assertTrue(query.contains("FILTER NOT EXISTS"))
        assertTrue(query.contains("LIMIT 264"))
        val complete = movie.copy(runtime = "123m", releaseInfo = "1999", genres = listOf("Action"))
        val completeQuery = OpenMetadata.wikiQuery(complete, movie.id, onlyFacts)
        assertFalse(completeQuery.contains("wdt:P136"))
        assertFalse(completeQuery.contains("p:P2047"))
        assertFalse(completeQuery.contains("p:P577"))
        val disabled = OpenMetadata.wikiQuery(missing, movie.id, onlyFacts.copy(useBasicInfo = false))
        assertFalse(disabled.contains("wdt:P136"))
        assertFalse(disabled.contains("p:P577"))
    }
}

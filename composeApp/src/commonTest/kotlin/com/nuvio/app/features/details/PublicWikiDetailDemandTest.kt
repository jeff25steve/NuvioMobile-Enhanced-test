package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.*

class PublicWikiDetailDemandTest {
    private val movie = MetaDetails("tt0133093", "movie", "Fixture", language = "English", country = "United States", runtime = "136m")
    private val detailsOnly = TmdbSettings(
        useBasicInfo = false, useCredits = false, useProductions = false, useNetworks = false,
        useArtwork = false, useEpisodes = false, useEpisodeRatings = false,
        useSeasonPosters = false, useMoreLikeThis = false, useCollections = false,
    )

    @Test fun noWikiRequestWhenAllEnabledDetailFactsAlreadyKnown() {
        assertFalse(OpenMetadata.needsWiki(movie, detailsOnly))
        assertFalse(OpenMetadata.needsWiki(movie.copy(type = "series", runtime = null), detailsOnly))
        assertFalse(OpenMetadata.needsWiki(movie.copy(language = " ", country = null, runtime = null), detailsOnly.copy(useDetails = false)))
    }

    @Test fun onlyMissingOrBlankDetailsEnterQueryIncludingRuntime() {
        val missingLanguage = movie.copy(language = " ")
        assertTrue(OpenMetadata.needsWiki(missingLanguage, detailsOnly))
        val languageQuery = OpenMetadata.wikiQuery(missingLanguage, movie.id, detailsOnly)
        assertTrue(languageQuery.contains("wdt:P364"))
        assertFalse(languageQuery.contains("wdt:P495"))
        assertFalse(languageQuery.contains("p:P2047"))

        val missingCountry = movie.copy(country = null)
        assertTrue(OpenMetadata.needsWiki(missingCountry, detailsOnly))
        val countryQuery = OpenMetadata.wikiQuery(missingCountry, movie.id, detailsOnly)
        assertTrue(countryQuery.contains("wdt:P495"))
        assertFalse(countryQuery.contains("wdt:P364"))

        val missingRuntime = movie.copy(runtime = "")
        assertTrue(OpenMetadata.needsWiki(missingRuntime, detailsOnly))
        val runtimeQuery = OpenMetadata.wikiQuery(missingRuntime, movie.id, detailsOnly)
        assertTrue(runtimeQuery.contains("p:P2047"))
        assertFalse(runtimeQuery.contains("wdt:P364"))
        assertFalse(runtimeQuery.contains("wdt:P495"))
    }

    @Test fun existingNetworkStillAllowsPreviouslyAdmittedDetailsAndNetworkQuery() {
        val known = movie.copy(networks = listOf(MetaCompany("Network")))
        val settings = detailsOnly.copy(useNetworks = true, useArtwork = true)
        assertTrue(OpenMetadata.needsWiki(known, settings))
        val query = OpenMetadata.wikiQuery(known, movie.id, settings)
        assertTrue(query.contains("wdt:P449"))
        assertTrue(query.contains("wdt:P154"))
        assertFalse(query.contains("wdt:P364"))
        assertFalse(query.contains("wdt:P495"))
        // Never introduce new network-only requests for already populated rows.
        assertFalse(OpenMetadata.needsWiki(known, settings.copy(useDetails = false)))
    }

    @Test fun preserveOtherAuthorizedRelationsAndOptionalArtwork() {
        val known = movie.copy(
            director = listOf("Director"), writer = listOf("Writer"), cast = listOf(MetaPerson("Actor")),
            productionCompanies = listOf(MetaCompany("Studio")), networks = listOf(MetaCompany("Network")),
        )
        val settings = detailsOnly.copy(useCredits = true, useProductions = true, useNetworks = true, useArtwork = true)
        assertTrue(OpenMetadata.needsWiki(known, settings))
        val query = OpenMetadata.wikiQuery(known, movie.id, settings)
        listOf("wdt:P272", "wdt:P449", "wdt:P57", "wdt:P58", "p:P161", "wdt:P154", "wdt:P18").forEach {
            assertTrue(query.contains(it), "Missing authorized relation: $it")
        }
        assertFalse(query.contains("wdt:P364"))
        assertFalse(query.contains("wdt:P495"))
    }
}

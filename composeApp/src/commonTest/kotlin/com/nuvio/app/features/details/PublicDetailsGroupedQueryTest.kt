package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublicDetailsGroupedQueryTest {
    private val movie = MetaDetails("tt1234567", "movie", "Exact movie")

    @Test
    fun independentRelationsAndGroupedCastAreBoundedBeforeTheLabelService() {
        val query = buildPublicDetailsQuery(movie, movie.id, TmdbSettings())
        assertTrue(query.contains("GROUP BY ?item ?kind ?entity"))
        assertTrue(query.contains("LIMIT 16"))
        assertTrue(query.contains("LIMIT 128"))
        assertTrue(query.contains("pq:P1545"))
        assertTrue(query.contains("MIN(?rs)"))
        assertTrue(query.contains("FILTER NOT EXISTS"))
        assertTrue(query.contains("ORDER BY ?sortKey LIMIT 264"))
        assertTrue(query.lastIndexOf("LIMIT 264") < query.indexOf("SERVICE wikibase:label"))
        assertEquals(1, Regex("SERVICE wikibase:label").findAll(query).count())
        val disabled = buildPublicDetailsQuery(movie, movie.id, TmdbSettings(
            useCredits = false, useArtwork = false, useCollections = false,
            useProductions = false, useNetworks = false,
        ))
        assertFalse(disabled.contains("p:P161"))
        assertFalse(disabled.contains("wdt:P179"))
        assertFalse(disabled.contains("wdt:P154"))
        assertFalse(disabled.contains("wdt:P18"))
        assertTrue(disabled.contains("wdt:P364"))
        assertTrue(disabled.contains("wdt:P495"))
    }

    @Test
    fun groupedCastBillingOrderIsUsedOnlyForVerifiedPositiveOrdinalAndExistingCreditsKeepPriority() {
        val rows = """{"results":{"bindings":[
          {"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"cast"},"entity":{"value":"http://www.wikidata.org/entity/Q2"},"entityLabel":{"value":"Second"},"character":{"value":"Role two"},"castOrder":{"value":"2"}},
          {"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"cast"},"entity":{"value":"http://www.wikidata.org/entity/Q3"},"entityLabel":{"value":"Unknown"},"roleLabel":{"value":"Role three"},"castOrder":{"value":"0"}},
          {"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"cast"},"entity":{"value":"http://www.wikidata.org/entity/Q4"},"entityLabel":{"value":"First"},"roleLabel":{"value":"Role one"},"castOrder":{"value":"1"}}
        ]}}"""
        val result = movie.withWikiDetails(rows, movie.id, TmdbSettings())
        assertEquals(listOf("First", "Second", "Unknown"), result.cast.map { it.name })
        assertEquals(listOf("Role one", "Role two", "Role three"), result.cast.map { it.role })
        val existing = movie.copy(cast = listOf(MetaPerson("Existing label", wikiId = "Q2")))
            .withWikiDetails(rows, movie.id, TmdbSettings())
        assertEquals("Existing label", existing.cast.first().name)
        assertEquals("Role two", existing.cast.first().role)
        val oldResponse = rows.replace(Regex(",\"castOrder\":\\{\"value\":\"[0-9]+\"\\}"), "")
        assertEquals(listOf("Second", "Unknown", "First"),
            movie.withWikiDetails(oldResponse, movie.id, TmdbSettings()).cast.map { it.name })
    }

    @Test
    fun groupedCollectionRetainsYearOnlyWithoutInventingADay() {
        val rows = """{"results":{"bindings":[
          {"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"film"},"series":{"value":"http://www.wikidata.org/entity/Q10"},"seriesLabel":{"value":"Series"},"entity":{"value":"http://www.wikidata.org/entity/Q1"},"entityLabel":{"value":"Exact movie"},"code":{"value":"tt1234567"},"release":{"value":"2024-06-01"},"precision":{"value":"11"}},
          {"item":{"value":"http://www.wikidata.org/entity/Q1"},"kind":{"value":"film"},"series":{"value":"http://www.wikidata.org/entity/Q10"},"seriesLabel":{"value":"Series"},"entity":{"value":"http://www.wikidata.org/entity/Q11"},"entityLabel":{"value":"Earlier film"},"code":{"value":"tt7654321"},"release":{"value":"2018"},"precision":{"value":"9"}}
        ]}}"""
        val result = movie.withWikiDetails(rows, movie.id, TmdbSettings())
        assertEquals(listOf("tt7654321", "tt1234567"), result.collectionItems.map { it.id })
        assertEquals("2018", result.collectionItems[0].releaseInfo)
        assertNull(result.collectionItems[0].rawReleaseDate)
        assertEquals("2024-06-01", result.collectionItems[1].rawReleaseDate)
    }
}

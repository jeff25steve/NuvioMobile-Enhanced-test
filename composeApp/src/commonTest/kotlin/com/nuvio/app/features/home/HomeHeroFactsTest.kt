package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomeHeroFactsTest {
    private val addonScore = MetaExternalRating("fixture-addon", 9.0)
    private val externalScore = MetaExternalRating("imdb", 8.6)

    @Test
    fun compactProjectionPreservesEveryHeroFactAndRatingIdentity() {
        val full = MetaDetails(
            id = "series-fixture",
            type = "series",
            name = "Original title",
            imdbId = "tt1234567",
            description = "Synopsis",
            releaseInfo = "2018",
            lastAirDate = "2024-12-01",
            status = "Ended",
            logo = "https://example.test/logo.png",
            genres = listOf("Drama", "Mystery"),
            imdbRating = "8.4",
            runtime = "52 min",
            ageRating = "TV-MA",
            language = "en",
            addonRatings = listOf(addonScore),
            externalRatings = listOf(MetaExternalRating("ignore-detail-ratings", 1.0)),
            videos = listOf(MetaVideo("episode-1", "Episode 1")),
            cast = listOf(MetaPerson("Actor")),
            moreLikeThis = listOf(MetaPreview("other", "movie", "Other title")),
        )
        val facts = full.toHomeHeroFacts()
        assertEquals(
            HomeHeroFacts(
                id = full.id, type = full.type, name = full.name, imdbId = full.imdbId,
                description = full.description, releaseInfo = full.releaseInfo,
                lastAirDate = full.lastAirDate, status = full.status, logo = full.logo,
                genres = full.genres, imdbRating = full.imdbRating, runtime = full.runtime,
                ageRating = full.ageRating, language = full.language, addonRatings = full.addonRatings,
            ),
            facts,
        )
        assertEquals(MetaDetails(full.id, full.type, full.name, imdbId = full.imdbId), facts.ratingLookupMeta())

        val preview = MetaPreview(full.id, full.type, "Catalogue title", releaseInfo = "2018")
        val item = preview.withHeroMeta(
            HomeHeroMeta(facts, ratings = listOf(externalScore)), true, setOf(addonScore.source),
        )
        assertEquals("Original title", item.name)
        assertEquals("Synopsis", item.description)
        assertEquals("2018 - 2024", item.releaseInfo)
        assertEquals(full.logo, item.logo)
        assertEquals(full.genres, item.genres)
        assertEquals(full.imdbRating, item.imdbRating)
        assertEquals(full.runtime, item.runtime)
        assertEquals(full.status, item.status)
        assertEquals(full.ageRating, item.ageRating)
        assertEquals(full.language, item.language)
        assertEquals(listOf(externalScore), item.externalRatings)
        assertEquals(listOf(addonScore), item.homeHeroAddonRatings)

        val offline = preview.withHeroMeta(
            HomeHeroMeta(full, detailsFromOffline = true), false, setOf(addonScore.source),
        )
        assertEquals("Catalogue title", offline.name)
        assertEquals("2018", offline.releaseInfo)
        assertEquals("Synopsis", offline.description)
        assertTrue(offline.homeHeroAddonRatings.isEmpty())
        assertTrue(preview.withHeroMeta(HomeHeroMeta(full), true, emptySet()).homeHeroAddonRatings.isEmpty())
    }

    @Test
    fun boundedCarouselRetainsCompactFactsWithoutOwningAnyEpisodeGraph() {
        val items = homeHeroMetadataItems(List(9) { index ->
            MetaPreview("series-$index", "series", "Title $index")
        })
        assertEquals(8, items.size)
        val cache = HomeHeroMetaCache()
        cache.retain(1, items.mapTo(mutableSetOf(), MetaPreview::stableKey))
        var projectedEpisodeRows = 0

        for (item in items) {
            val full = MetaDetails(
                item.id, item.type, item.name,
                videos = List(500) { index -> MetaVideo("${item.id}-$index", "Episode $index") },
                cast = List(48) { index -> MetaPerson("Actor $index") },
                moreLikeThis = listOf(MetaPreview("related", "movie", "Related title")),
                collectionItems = listOf(MetaPreview("collection", "movie", "Collection title")),
            )
            projectedEpisodeRows += full.videos.size
            cache.update(1, item.stableKey()) { it.copy(details = full.toHomeHeroFacts()) }
            assertEquals(500, full.videos.size)
            assertEquals(48, full.cast.size)
        }
        assertEquals(4_000, projectedEpisodeRows)
        val retained = cache.snapshot.value.metasFor(1)
        assertEquals(8, retained.size)
        for ((key, meta) in retained) {
            val facts = assertNotNull(meta.details)
            assertEquals("series:${facts.id}", key)
            // The retained value has the narrow HomeHeroFacts type. Its
            // independently constructed lookup DTO has no nested detail data.
            val ratingInput = facts.ratingLookupMeta()
            assertTrue(ratingInput.videos.isEmpty())
            assertTrue(ratingInput.cast.isEmpty())
            assertTrue(ratingInput.moreLikeThis.isEmpty())
            assertTrue(ratingInput.collectionItems.isEmpty())
        }
        cache.retain(2, emptySet())
        assertTrue(cache.snapshot.value.metasFor(2).isEmpty())
    }

    @Test
    fun compactFactsOwnOnlyTheirImmutableListSnapshots() {
        val genres = mutableListOf("Drama")
        val addonScores = mutableListOf(addonScore)
        val full = MetaDetails("fixture", "movie", "Title", genres = genres, addonRatings = addonScores)
        val facts = full.toHomeHeroFacts()
        genres += "Action"
        addonScores.clear()
        assertEquals(listOf("Drama"), facts.genres)
        assertEquals(listOf(addonScore), facts.addonRatings)
    }
}

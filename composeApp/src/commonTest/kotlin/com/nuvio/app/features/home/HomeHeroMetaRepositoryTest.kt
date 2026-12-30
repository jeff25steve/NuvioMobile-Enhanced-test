package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsParser
import com.nuvio.app.features.details.MetaExternalRating
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeHeroMetaRepositoryTest {

    private val preview = MetaPreview(
        id = "tt1",
        type = "series",
        name = "Show",
        imdbRating = "7.1",
        genres = listOf("Drama"),
        runtime = "52 min",
        status = "Continuing",
    )

    @Test
    fun `bounded carousel metadata plan prioritizes first unique cards`() {
        val cards = (1..12).map { preview.copy(id = "tt$it") }
        val duplicate = cards.first().copy(name = "Later duplicate")
        val plan = homeHeroMetadataItems(listOf(cards.first(), duplicate) + cards.drop(1))
        assertEquals(cards.take(8), plan)
        assertEquals(plan.map(MetaPreview::stableKey),
            homeHeroMetadataItems(plan.map { it.copy(description = "Hydrated synopsis", imdbRating = "8.0") })
                .map(MetaPreview::stableKey))
        assertEquals(emptyList(), homeHeroMetadataItems(emptyList()))
    }

    @Test
    fun `full meta fills hero fields over catalog values`() {
        val merged = preview.withHeroMeta(
            HomeHeroMeta(
                details = MetaDetails(
                    id = "tt1",
                    type = "series",
                    name = "Show",
                    imdbRating = "8.4",
                    genres = listOf("Crime"),
                    runtime = "58 min",
                    status = "Ended",
                    ageRating = "TV-MA",
                    language = "en",
                    description = "A detailed synopsis",
                    releaseInfo = "2014",
                ),
            ),
            useOriginalTitle = false,
        )

        assertEquals("8.4", merged.imdbRating)
        assertEquals(listOf("Crime"), merged.genres)
        assertEquals("58 min", merged.runtime)
        assertEquals("Ended", merged.status)
        assertEquals("TV-MA", merged.ageRating)
        assertEquals("en", merged.language)
        assertEquals("A detailed synopsis", merged.description)
        assertEquals("2014", merged.releaseInfo)
    }

    @Test
    fun `catalog values stay when full meta has gaps`() {
        val merged = preview.withHeroMeta(
            HomeHeroMeta(
                details = MetaDetails(
                    id = "tt1",
                    type = "series",
                    name = "Show",
                    imdbRating = " ",
                    runtime = "",
                ),
            ),
            useOriginalTitle = false,
        )

        assertEquals("7.1", merged.imdbRating)
        assertEquals(listOf("Drama"), merged.genres)
        assertEquals("52 min", merged.runtime)
        assertEquals("Continuing", merged.status)
        assertEquals(null, merged.ageRating)
    }

    @Test
    fun `invalid detail scores cannot erase a valid catalogue score`() {
        val catalog = HomeCatalogParser.parseCatalogResponse(
            """{"metas":[{"id":"tt1","type":"series","name":"Show","imdbRating":"7.1"}]}""",
        ).items.single()
        for (rating in listOf("N/A", "0", "-1", "10.1", "NaN", "Infinity")) {
            val details = MetaDetailsParser.parse(
                """{"meta":{"id":"tt1","type":"series","name":"Show","imdbRating":"$rating"}}""",
            )
            assertEquals(rating, details.imdbRating)
            assertEquals("7.1", catalog.withHeroMeta(HomeHeroMeta(details = details), false).imdbRating, rating)
        }
    }

    @Test
    fun `valid detail score wins without inventing a rating when both are invalid`() {
        val catalog = HomeCatalogParser.parseCatalogResponse(
            """{"metas":[{"id":"tt1","type":"series","name":"Show","imdbRating":"N/A"}]}""",
        ).items.single()
        val invalid = MetaDetailsParser.parse(
            """{"meta":{"id":"tt1","type":"series","name":"Show","imdbRating":"0"}}""",
        )
        val valid = MetaDetailsParser.parse(
            """{"meta":{"id":"tt1","type":"series","name":"Show","imdbRating":" 10.0 "}}""",
        )
        assertEquals(null, catalog.withHeroMeta(HomeHeroMeta(details = invalid), false).imdbRating)
        assertEquals(" 10.0 ", catalog.withHeroMeta(HomeHeroMeta(details = valid), false).imdbRating)
        assertEquals(" 10.0 ", preview.withHeroMeta(HomeHeroMeta(details = valid), false).imdbRating)
    }

    @Test
    fun `zero detail runtime cannot hide an available positive catalogue duration`() {
        val catalog = HomeCatalogParser.parseCatalogResponse(
            """{"metas":[{"id":"tt1","type":"series","name":"Show","runtime":"52 min"}]}""",
        ).items.single()
        for (runtime in listOf("0", "0 min", "0h 0m", "0:00")) {
            val details = MetaDetailsParser.parse(
                """{"meta":{"id":"tt1","type":"series","name":"Show","runtime":"$runtime"}}""",
            )
            assertEquals(runtime, details.runtime)
            assertEquals("52 min", catalog.withHeroMeta(HomeHeroMeta(details = details), false).runtime, runtime)
        }
    }

    @Test
    fun `positive and unparsed detail runtimes retain their original precedence`() {
        val catalog = HomeCatalogParser.parseCatalogResponse(
            """{"metas":[{"id":"tt1","type":"series","name":"Show","runtime":"52 min"}]}""",
        ).items.single()
        for (runtime in listOf("58 min", " Feature length ", "0 movies", "0h bonus", "35791395h")) {
            val details = MetaDetailsParser.parse(
                """{"meta":{"id":"tt1","type":"series","name":"Show","runtime":"$runtime"}}""",
            )
            assertEquals(runtime, catalog.withHeroMeta(HomeHeroMeta(details = details), false).runtime)
        }
        val zero = MetaDetailsParser.parse(
            """{"meta":{"id":"tt1","type":"series","name":"Show","runtime":"0 min"}}""",
        )
        assertEquals("0 min", catalog.copy(runtime = null).withHeroMeta(HomeHeroMeta(details = zero), false).runtime)
        assertEquals("0 min", catalog.copy(runtime = "Feature length").withHeroMeta(HomeHeroMeta(details = zero), false).runtime)
    }

    @Test
    fun `blank catalog release falls back to actual detail release`() {
        val details = HomeHeroMeta(
            details = MetaDetails(id = "tt1", type = "series", name = "Show", releaseInfo = "2014"),
        )

        assertEquals("2014", preview.copy(releaseInfo = "  ").withHeroMeta(details, false).releaseInfo)
        assertEquals("2014", preview.copy(releaseInfo = "").withHeroMeta(details, false).releaseInfo)
        assertEquals("2019", preview.copy(releaseInfo = "2019").withHeroMeta(details, false).releaseInfo)
    }

    @Test
    fun `blank-only detail genre list cannot erase catalog genres`() {
        val blankDetails = HomeHeroMeta(
            details = MetaDetails(id = "tt1", type = "series", name = "Show", genres = listOf("", " ")),
        )
        val realDetails = HomeHeroMeta(
            details = MetaDetails(id = "tt1", type = "series", name = "Show", genres = listOf(" ", "Crime", "Drama")),
        )

        assertEquals(listOf("Drama"), preview.withHeroMeta(blankDetails, false).genres)
        assertEquals(listOf(" ", "Crime", "Drama"), preview.withHeroMeta(realDetails, false).genres)
    }

    @Test
    fun `ratings attach without full meta`() {
        val ratings = listOf(MetaExternalRating(source = "imdb", value = 8.4))

        val merged = preview.withHeroMeta(
            HomeHeroMeta(ratings = ratings),
            useOriginalTitle = false,
        )

        assertEquals(ratings, merged.externalRatings)
        assertEquals("7.1", merged.imdbRating)
        assertEquals("52 min", merged.runtime)
    }

    @Test
    fun `full meta logo replaces a missing catalog logo`() {
        val merged = preview.withHeroMeta(
            HomeHeroMeta(
                details = MetaDetails(
                    id = "tt1",
                    type = "series",
                    name = "Show",
                    logo = "https://image.tmdb.org/t/p/w500/logo.png",
                ),
            ),
            useOriginalTitle = false,
        )

        assertEquals("https://image.tmdb.org/t/p/w500/logo.png", merged.logo)
    }

    @Test
    fun `catalog synopsis remains preferred when full metadata has a description`() {
        val catalogSynopsis = "The catalogue synopsis"
        val merged = preview.copy(description = catalogSynopsis).withHeroMeta(
            HomeHeroMeta(
                details = MetaDetails(
                    id = "tt1",
                    type = "series",
                    name = "Show",
                    description = "A detailed synopsis",
                ),
            ),
            useOriginalTitle = false,
        )

        assertEquals(catalogSynopsis, merged.description)
    }

    @Test
    fun `original title preference is applied without reloading hero metadata`() {
        val details = HomeHeroMeta(
            details = MetaDetails(
                id = "tt1",
                type = "series",
                name = "Original title",
            ),
        )

        assertEquals("Show", preview.withHeroMeta(details, useOriginalTitle = false).name)
        assertEquals("Original title", preview.withHeroMeta(details, useOriginalTitle = true).name)
    }

    @Test
    fun `details already cached by the shared repository do not need another fetch`() {
        val repositoryCachedDetails = MetaDetails(
            id = "tt1",
            type = "series",
            name = "Show",
        ).toHomeHeroFacts()

        assertFalse(needsHomeHeroDetailsFetch(null, repositoryCachedDetails))
    }

    @Test
    fun `offline fallback remains displayable but cannot suppress provider hydration`() {
        val offline = MetaDetails(id = "tt1", type = "series", name = "Show",
            description = "Saved synopsis")
        val fallback = HomeHeroMeta(details = offline, detailsFromOffline = true)
        assertTrue(needsHomeHeroDetailsFetch(fallback))
        assertEquals("Saved synopsis", preview.withHeroMeta(fallback, useOriginalTitle = false).description)
        val online = offline.copy(ageRating = "TV-MA", imdbRating = "8.4").toHomeHeroFacts()
        assertFalse(needsHomeHeroDetailsFetch(fallback, online))
        assertFalse(needsHomeHeroDetailsFetch(fallback.copy(details = online, detailsFromOffline = false)))
        assertEquals("TV-MA", preview.withHeroMeta(fallback.copy(details = online, detailsFromOffline = false),
            useOriginalTitle = false).ageRating)
    }

    @Test
    fun `missing hero details still need a fetch when neither cache has them`() {
        assertTrue(needsHomeHeroDetailsFetch(null, null))
    }

    @Test
    fun `loaded hero details do not need another lookup`() {
        assertTrue(needsHomeHeroDetailsFetch(null))
        assertTrue(needsHomeHeroDetailsFetch(HomeHeroMeta()))
        assertFalse(
            needsHomeHeroDetailsFetch(
                HomeHeroMeta(
                    details = MetaDetails(
                        id = "tt1",
                        type = "series",
                        name = "Show",
                    ),
                ),
            ),
        )
    }
}

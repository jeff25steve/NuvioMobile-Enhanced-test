package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetails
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
        )

        assertFalse(needsHomeHeroDetailsFetch(null, repositoryCachedDetails))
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

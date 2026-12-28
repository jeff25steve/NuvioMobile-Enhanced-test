package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class PersonFilmographyCreditsTest {
    @Test
    fun movieAndSeriesWithSameTmdbNumberBothRemainVisible() {
        val movie = MetaPreview("tmdb:123", "movie", "Film")
        val series = MetaPreview("tmdb:123", "series", "Series")
        assertEquals(listOf(movie, series), personFilmographyCredits(listOf(movie), listOf(series)))
    }

    @Test
    fun duplicatesWithinExactMediaTypeRetainFirstProviderOrderAndMetadata() {
        val firstMovie = MetaPreview("tmdb:123", "movie", "First", poster = "https://example.test/first.jpg")
        val duplicate = firstMovie.copy(name = "Later", poster = null)
        val series = MetaPreview("tmdb:123", "series", "Series")
        val another = MetaPreview("tt0012345", "series", "Another")
        assertEquals(
            listOf(firstMovie, series, another),
            personFilmographyCredits(listOf(firstMovie, duplicate), listOf(series, another, series.copy(name = "Later series"))),
        )
    }
}

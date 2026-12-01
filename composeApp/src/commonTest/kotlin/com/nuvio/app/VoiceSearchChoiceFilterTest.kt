package com.nuvio.app

import com.nuvio.app.features.voice.VoiceSearchCandidate
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchChoiceFilterTest {
    @Test
    fun countsIncludeCanonicalMovieAndSeriesAliases() {
        val choices = listOf(
            candidate("movie", "movie"),
            candidate("film", "Film"),
            candidate("series", "series"),
            candidate("tv", "TV Show"),
        )

        assertEquals(
            VoiceSearchChoiceCounts(all = 4, movies = 2, tvShows = 2),
            voiceSearchChoiceCounts(choices),
        )
    }

    @Test
    fun movieFilterExcludesSeriesCandidates() {
        val choices = listOf(
            candidate("movie", "movie"),
            candidate("series", "series"),
            candidate("film", "film"),
        )

        assertEquals(
            listOf("movie", "film"),
            filterVoiceSearchChoices(choices, VoiceSearchChoiceFilter.Movies).map { it.mediaId },
        )
    }

    @Test
    fun tvFilterIncludesTvAliasesAndAllFilterPreservesTheOriginalOrder() {
        val choices = listOf(
            candidate("first", "tv"),
            candidate("movie", "movie"),
            candidate("second", "series"),
        )

        assertEquals(
            listOf("first", "second"),
            filterVoiceSearchChoices(choices, VoiceSearchChoiceFilter.TvShows).map { it.mediaId },
        )
        assertEquals(
            choices,
            filterVoiceSearchChoices(choices, VoiceSearchChoiceFilter.All),
        )
    }

    private fun candidate(id: String, type: String) = VoiceSearchCandidate(
        mediaId = id,
        mediaType = type,
        title = id,
        sourceLabel = "test",
        score = 1_000,
    )
}

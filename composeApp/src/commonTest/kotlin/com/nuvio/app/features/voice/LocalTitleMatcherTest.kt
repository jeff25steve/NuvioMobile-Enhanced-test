package com.nuvio.app.features.voice

import com.nuvio.app.features.details.MetaDetails
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LocalTitleMatcherTest {
    private fun candidate(id: String, type: String, title: String) =
        LocalTitleCandidate(
            id = id,
            type = type,
            title = title,
            meta = MetaDetails(id = id, type = type, name = title),
        )

    @Test
    fun exactMatchIgnoresCaseAndPunctuation() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "THE LORD OF THE RINGS!",
            candidates = listOf(candidate("1", "movie", "The Lord of the Rings")),
            includeMovies = true,
            includeTvShows = true,
        )
        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1", result.candidate.id)
    }

    @Test
    fun closeSpokenTitleToleratesOneSmallRecognitionError() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "interstelar",
            candidates = listOf(candidate("1", "movie", "Interstellar")),
            includeMovies = true,
            includeTvShows = false,
        )
        assertIs<LocalTitleMatch.Found>(result)
    }

    @Test
    fun disabledMediaTypesAreNotConsidered() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "The Office",
            candidates = listOf(
                candidate("movie", "movie", "The Office"),
                candidate("series", "series", "The Office"),
            ),
            includeMovies = false,
            includeTvShows = true,
        )
        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("series", result.candidate.id)
    }

    @Test
    fun similarlyScoredTitlesAreReportedAsAmbiguous() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Dune",
            candidates = listOf(
                candidate("1", "movie", "Dune"),
                candidate("2", "movie", "Dune"),
            ),
            includeMovies = true,
            includeTvShows = true,
        )
        assertIs<LocalTitleMatch.Ambiguous>(result)
        assertEquals(2, result.candidates.size)
    }

    @Test
    fun shortQueriesNeverGuess() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "it",
            candidates = listOf(candidate("1", "movie", "It")),
            includeMovies = true,
            includeTvShows = true,
        )
        assertEquals(LocalTitleMatch.NoMatch, result)
    }

    @Test
    fun weakMatchesReturnNoMatch() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "completely different",
            candidates = listOf(candidate("1", "movie", "The Matrix")),
            includeMovies = true,
            includeTvShows = true,
        )
        assertEquals(LocalTitleMatch.NoMatch, result)
    }
}

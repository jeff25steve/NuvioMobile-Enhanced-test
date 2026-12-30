package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VoiceSequelEquivalenceTest {
    private fun title(id: String, name: String, type: String = "movie") =
        LocalTitleCandidate(id = id, type = type, title = name)

    private fun match(query: String, vararg titles: LocalTitleCandidate): LocalTitleMatch =
        LocalTitleMatcher.match(query, titles.toList(), includeMovies = true, includeTvShows = true)

    @Test
    fun spokenNumberCanFindAnExplicitRomanSequelWithoutAutoOpeningIt() {
        val roman = title("rocky-iv", "Rocky IV")
        for (query in listOf("Rocky four", "Rocky 4")) {
            val result = assertIs<LocalTitleMatch.Ambiguous>(match(query, roman))
            assertEquals(listOf(roman), result.candidates.map { it.candidate })
            assertTrue(result.candidates.single().score < 1_000)
        }
        val digit = title("rocky-4", "Rocky 4")
        val result = assertIs<LocalTitleMatch.Ambiguous>(match("Rocky IV", digit))
        assertEquals(digit, result.candidates.single().candidate)

        // Longer exact-base titles may already qualify under the old normal
        // matcher. Preserve that legitimate result rather than forcing a tap.
        val episode = title("episode-4", "Star Wars Episode 4")
        when (val longResult = match("Star Wars Episode IV", episode)) {
            is LocalTitleMatch.Found -> assertEquals(episode, longResult.candidate)
            is LocalTitleMatch.Ambiguous -> assertEquals(listOf(episode), longResult.candidates.map { it.candidate })
            LocalTitleMatch.NoMatch -> error("The exact-number title must remain available")
        }
    }

    @Test
    fun exactCanonicalOrMetadataAlternateTitleWinsOverOrthographicSuggestion() {
        val roman = title("roman", "Rocky IV")
        val literal = title("literal", "Rocky Four")
        assertEquals(literal, assertIs<LocalTitleMatch.Found>(match("Rocky Four", roman, literal)).candidate)
        assertEquals(roman, assertIs<LocalTitleMatch.Found>(match("Rocky IV", roman, literal)).candidate)
        val actualAlias = roman.copy(alternateTitles = listOf("Rocky Four"))
        assertEquals(actualAlias, assertIs<LocalTitleMatch.Found>(match("Rocky Four", actualAlias)).candidate)
    }

    @Test
    fun explicitDifferentSequelNumberCannotBeRescuedByFuzzyTitleSimilarity() {
        val wrong = title("wrong", "Mission Impossible 5")
        assertIs<LocalTitleMatch.NoMatch>(match("Mission Impossible 4", wrong))
        val correct = title("correct", "Mission Impossible IV")
        // Preserve a preexisting genuine fuzzy match to the correct sequel;
        // new orthographic-only evidence itself never auto-opens.
        when (val result = match("Mission Impossible 4", wrong, correct)) {
            is LocalTitleMatch.Found -> assertEquals(correct, result.candidate)
            is LocalTitleMatch.Ambiguous -> assertEquals(listOf(correct), result.candidates.map { it.candidate })
            LocalTitleMatch.NoMatch -> error("The exact-number sequel must remain available")
        }
    }

    @Test
    fun multipleExactSequelHintsRemainAChooserAndDoNotConflateDistinctNumbers() {
        val four = title("four", "Rocky IV")
        val five = title("five", "Rocky V")
        val variants = LocalTitleMatcher.match(
            spokenTitles = listOf("Rocky four", "Rocky five"),
            candidates = listOf(four, five),
            includeMovies = true,
            includeTvShows = true,
        )
        val result = assertIs<LocalTitleMatch.Ambiguous>(variants)
        assertEquals(setOf(four, five), result.candidates.map { it.candidate }.toSet())
    }

    @Test
    fun arbitraryWordsUnclearRomanLettersAndNumericTitleYearsDoNotBecomeAliases() {
        assertIs<LocalTitleMatch.NoMatch>(match("Rocky cuatro", title("iv", "Rocky IV")))
        assertIs<LocalTitleMatch.NoMatch>(match("Malcolm ten", title("x", "Malcolm X")))
        assertIs<LocalTitleMatch.NoMatch>(match("Episode four", title("generic", "Episode IV")))
        assertIs<LocalTitleMatch.NoMatch>(match("rocky four", title("lowercase", "Rocky iv")))
        val year = title("year", "Blade Runner 2049")
        assertEquals(year, assertIs<LocalTitleMatch.Found>(match("Blade Runner 2049", year)).candidate)
    }
}

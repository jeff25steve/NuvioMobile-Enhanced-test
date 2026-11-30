package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LocalTitleMatcherTest {
    private fun candidate(
        id: String,
        type: String,
        title: String,
        preferredMetaProviderKey: String? = null,
    ) = LocalTitleCandidate(
        id = id,
        type = type,
        title = title,
        preferredMetaProviderKey = preferredMetaProviderKey,
    )

    @Test
    fun candidatePrecomputesNormalizedTitleAndWordSet() {
        val indexed = candidate("1", "movie", "The Lord of the Rings!")

        assertEquals("movie", indexed.normalizedMediaType)
        assertEquals("the lord of the rings", indexed.normalizedTitle)
        assertEquals(setOf("the", "lord", "of", "rings"), indexed.normalizedWords)
    }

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
    fun titleMatchesWhenSpokenQueryOmitsLeadingArticle() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Hunger Games",
            candidates = listOf(candidate("1", "movie", "The Hunger Games")),
            includeMovies = true,
            includeTvShows = true,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1", result.candidate.id)
        assertEquals(1_000, result.score)
    }

    @Test
    fun bestRecognizerAlternativeCanRecoverAnIncorrectFirstHypothesis() {
        val result = LocalTitleMatcher.match(
            spokenTitles = listOf("under games", "Hunger Games"),
            candidates = listOf(candidate("1", "movie", "The Hunger Games")),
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
    fun titleVariantsAreNormalizedAndBoundedWhenCandidatesAreBuilt() {
        val candidate = LocalTitleCandidate(
            id = "1",
            type = "movie",
            title = "The Matrix",
            alternateTitles = listOf(
                "Matrix Reloaded",
                " MATRIX RELOADED ",
                "A Very Long Alias ".repeat(20),
            ),
        )

        assertEquals("matrix", candidate.normalizedSearchTitleVariants[0])
        assertEquals("matrix reloaded", candidate.normalizedSearchTitleVariants[1])
        assertEquals(3, candidate.normalizedSearchTitleVariants.size)
        assertTrue(candidate.normalizedSearchTitleVariants.last().length <= 160)
    }

    @Test
    fun fixedEvaluationCorpusRecognisesCompleteAndVerifiedAlternateTitles() {
        val cases = listOf(
            "The Matrix" to LocalTitleCandidate("matrix", "movie", "The Matrix"),
            "Lord Rings" to LocalTitleCandidate("lotr", "movie", "The Lord of the Rings"),
            "The Quiet Girl" to LocalTitleCandidate(
                id = "quiet-girl",
                type = "movie",
                title = "An Cailín Ciúin",
                alternateTitles = listOf("The Quiet Girl"),
            ),
            "The Banshees of Inisherin" to LocalTitleCandidate(
                "banshees",
                "movie",
                "The Banshees of Inisherin",
            ),
            "Spider Man No Way Home" to LocalTitleCandidate(
                "no-way-home",
                "movie",
                "Spider-Man: No Way Home",
            ),
        )

        cases.forEach { (spokenTitle, expected) ->
            val result = LocalTitleMatcher.match(
                spokenTitle = spokenTitle,
                candidates = listOf(expected),
                includeMovies = true,
                includeTvShows = true,
            )
            assertIs<LocalTitleMatch.Found>(result, "Failed to match $spokenTitle")
            assertEquals(expected.id, result.candidate.id, "Wrong result for $spokenTitle")
        }
    }

    @Test
    fun shortReorderedAndIncompleteTitlesDoNotMatchDistinctiveSequels() {
        val cases = listOf(
            "Dune" to LocalTitleCandidate("dune-two", "movie", "Dune Part Two"),
            "The Matrix" to LocalTitleCandidate("matrix-reloaded", "movie", "The Matrix Reloaded"),
            "Rings Lord" to LocalTitleCandidate("lotr", "movie", "The Lord of the Rings"),
            "Up" to LocalTitleCandidate("up-in-the-air", "movie", "Up in the Air"),
        )

        cases.forEach { (spokenTitle, candidate) ->
            assertEquals(
                LocalTitleMatch.NoMatch,
                LocalTitleMatcher.match(
                    spokenTitle = spokenTitle,
                    candidates = listOf(candidate),
                    includeMovies = true,
                    includeTvShows = true,
                ),
                "Unexpected match for $spokenTitle",
            )
        }
    }

    @Test
    fun sameTitleAcrossMovieAndSeriesRemainsAmbiguous() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "The Bear",
            candidates = listOf(
                LocalTitleCandidate("the-bear-film", "movie", "The Bear"),
                LocalTitleCandidate("the-bear-series", "series", "The Bear"),
            ),
            includeMovies = true,
            includeTvShows = true,
        )

        assertIs<LocalTitleMatch.Ambiguous>(result)
        assertEquals(2, result.candidates.size)
    }

    @Test
    fun titlePrefixesDoNotIgnoreDistinctiveSequelWords() {
        assertEquals(null, LocalTitleMatcher.scoreTitle("Dune", "Dune Part Two"))
        assertEquals(null, LocalTitleMatcher.scoreTitle("The Matrix", "The Matrix Reloaded"))
    }

    @Test
    fun fuzzyMatcherAcceptsTheExact84PercentSimilarityBoundary() {
        val spokenTitle = "a".repeat(100)
        val candidateTitle = "b".repeat(16) + "a".repeat(84)

        assertEquals(840, LocalTitleMatcher.scoreTitle(spokenTitle, candidateTitle))
    }

    @Test
    fun fuzzyMatcherRejectsOneEditBeyondTheSimilarityBoundary() {
        val spokenTitle = "a".repeat(100)
        val candidateTitle = "b".repeat(17) + "a".repeat(83)

        assertEquals(null, LocalTitleMatcher.scoreTitle(spokenTitle, candidateTitle))
    }

    @Test
    fun fuzzyMatcherRejectsImpossibleLengthDifferences() {
        assertEquals(
            null,
            LocalTitleMatcher.scoreTitle(
                spokenTitle = "interstellar",
                candidateTitle = "a much longer unrelated title with several extra words",
            ),
        )
    }

    @Test
    fun contextualPhraseSelectionIsBoundedUniqueAndStable() {
        val candidates = listOf(
            candidate("1", "movie", "The Matrix"),
            candidate("2", "movie", "The Matrix!"),
            candidate("3", "series", "The Office"),
            candidate("4", "movie", "   "),
        )

        assertEquals(
            listOf("The Matrix", "The Office"),
            buildVoiceSearchContextualPhrases(candidates),
        )
        assertEquals(emptyList(), buildVoiceSearchContextualPhrases(emptyList()))
    }


    @Test
    fun contextualHintsPreferCompleteTitlesAndDistinctivePairsOverGenericSingleWords() {
        assertEquals(listOf("Dark Knight"), voiceSearchContextTerms("Dark Knight"))
        assertEquals(listOf("Dune"), voiceSearchContextTerms("Dune"))
    }

    @Test
    fun contextualPhraseSelectionRespectsRequestedLimitAndSamplesAcrossIndex() {
        val candidates = (0 until 250).map { index ->
            candidate(index.toString(), "movie", "Title $index")
        }

        val selected = buildVoiceSearchContextualPhrases(candidates, maxPhrases = 25)

        assertEquals(25, selected.size)
        assertEquals("Title 0", selected.first())
        assertEquals("Title 240", selected.last())
    }

    @Test
    fun missingArticleAroundDistinctiveTitleWordsCanStillMatch() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Lord Rings",
            candidates = listOf(candidate("1", "movie", "The Lord of the Rings")),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1", result.candidate.id)
    }

    @Test
    fun genericSingleWordDoesNotRecoverAComplexTitle() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "the",
            candidates = listOf(candidate("1", "movie", "The Lord of the Rings")),
            includeMovies = true,
            includeTvShows = false,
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
    @Test
    fun metadataBackedAlternateTitleCanRecoverSpokenName() {
        val indexed = LocalTitleCandidate(
            id = "1",
            type = "movie",
            title = "Official Catalogue Title",
            alternateTitles = listOf("The Original Name"),
        )
        val result = LocalTitleMatcher.match(
            spokenTitle = "The Original Name",
            candidates = listOf(indexed),
            includeMovies = true,
            includeTvShows = false,
        )
        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1", result.candidate.id)
    }

    @Test
    fun wordContainmentRecoversTitlesAcrossMissingFunctionWords() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "lord rings",
            candidates = listOf(
                candidate("1", "movie", "The Lord of the Rings"),
                candidate("2", "movie", "The Lord Rings Again"),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1", result.candidate.id)
    }

    @Test
    fun recognizerAlternativesAreConfidenceRankedAndNormalized() {
        assertEquals(
            listOf("The Office", "The Matrix"),
            rankVoiceSearchTranscriptAlternatives(
                listOf(
                    VoiceSearchTranscriptAlternative("The Matrix", 0.82f),
                    VoiceSearchTranscriptAlternative("The Office", 0.91f),
                    VoiceSearchTranscriptAlternative("the matrix!", 0.70f),
                ),
            ),
        )
    }



    @Test
    fun confidenceIsAttachedBeforeDuplicateHypothesesAreRemoved() {
        assertEquals(
            listOf("The Matrix", "The Office"),
            rankVoiceSearchTranscriptAlternatives(
                listOf(
                    VoiceSearchTranscriptAlternative("The Matrix", 0.20f),
                    VoiceSearchTranscriptAlternative("The Office", 0.80f),
                    VoiceSearchTranscriptAlternative("the matrix!", 0.99f),
                ),
            ),
        )
    }

    @Test
    fun alternativesWithoutConfidenceKeepRecognizerOrder() {
        assertEquals(
            listOf("A Longer Spoken Title", "Short"),
            rankVoiceSearchTranscriptAlternatives(
                listOf(
                    VoiceSearchTranscriptAlternative("A Longer Spoken Title"),
                    VoiceSearchTranscriptAlternative("Short"),
                ),
            ),
        )
    }


    @Test
    fun confidenceCanResolveCloseTitleMatchesWithoutOverridingLargeMatchDifferences() {
        val result = LocalTitleMatcher.match(
            spokenTitles = listOf("The Matrix", "The Matrix Reloaded"),
            transcriptConfidenceScores = listOf(0.20f, 0.95f),
            candidates = listOf(
                candidate("1", "movie", "The Matrix"),
                candidate("2", "movie", "The Matrix Reloaded"),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("2", result.candidate.id)
    }


    @Test
    fun providerSpecificIdsRemainDistinctAndMatchingPreservesTheSelectedProvider() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "The Matrix",
            candidates = listOf(
                candidate("shared-id", "movie", "The Matrix", "provider-a"),
                candidate("shared-id", "movie", "The Matrix Reloaded", "provider-b"),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("The Matrix", result.candidate.title)
        assertEquals("provider-a", result.candidate.preferredMetaProviderKey)
    }

    @Test
    fun reorderedDistinctTitleWordsDoNotProduceAContainedTitleMatch() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Star Wars Sith Revenge",
            candidates = listOf(candidate("1", "movie", "Star Wars: Revenge of the Sith")),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.NoMatch>(result)
    }

    @Test
    fun orderedTitleWordsCanSkipAnInternalFunctionWord() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Star Wars Revenge Sith",
            candidates = listOf(candidate("1", "movie", "Star Wars: Revenge of the Sith")),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1", result.candidate.id)
    }
}

package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class LocalTitleMatcherTest {
    private fun candidate(
        id: String,
        type: String,
        title: String,
        preferredMetaProviderKey: String? = null,
        alternateTitles: List<String> = emptyList(),
        releaseYear: Int? = null,
    ) = LocalTitleCandidate(
        id = id,
        type = type,
        title = title,
        alternateTitles = alternateTitles,
        preferredMetaProviderKey = preferredMetaProviderKey,
        releaseYear = releaseYear,
    )

    @Test
    fun candidatePrecomputesNormalizedTitleAndWordSet() {
        val indexed = candidate("1", "movie", "The Lord of the Rings!")

        assertEquals("movie", indexed.normalizedMediaType)
        assertEquals("the lord of the rings", indexed.normalizedTitle)
        assertEquals(setOf("the", "lord", "of", "rings"), indexed.normalizedWords)
    }

    @Test
    fun normalisationFoldsLatinDiacriticsAndCombiningMarks() {
        assertEquals("amelie", LocalTitleMatcher.normalize("Amélie"))
        assertEquals("amelie", LocalTitleMatcher.normalize("Ame\u0301lie"))
        assertEquals("aeon cafe", LocalTitleMatcher.normalize("Æon Café"))
        assertEquals("strasse", LocalTitleMatcher.normalize("Straße"))
    }

    @Test
    fun normalizationFoldsFullWidthLatinDigitsAndUnicodeSpacing() {
        assertEquals(
            "spider man no way home 2049",
            LocalTitleMatcher.normalize("Ｓｐｉｄｅｒ　Ｍａｎ：Ｎｏ　Ｗａｙ　Ｈｏｍｅ　２０４９"),
        )
        assertEquals("l amour", LocalTitleMatcher.normalize("L’amour"))
    }

    @Test
    fun fullWidthSpokenTitlesMatchTheirAsciiCatalogueEntries() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Ｔｈｅ Ｍａｔｒｉｘ",
            candidates = listOf(candidate("matrix", "movie", "The Matrix")),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("matrix", result.candidate.id)
    }

    @Test
    fun diacriticFoldStillPreservesNonLatinScripts() {
        assertEquals("東京", LocalTitleMatcher.normalize("東京"))
        assertEquals("москва", LocalTitleMatcher.normalize("Москва"))
        assertEquals("हिन्दी", LocalTitleMatcher.normalize("हिन्दी"))
    }

    @Test
    fun accentInsensitiveMatchingDoesNotRequireRemoteMetadata() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Amelie",
            candidates = listOf(candidate("amelie", "movie", "Amélie")),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("amelie", result.candidate.id)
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
    fun cancellableMatcherReturnsTheSameBestResultAsTheSynchronousPath() = runTest {
        val candidates = listOf(
            candidate("weak", "movie", "The Matrix Reloaded"),
            candidate("exact", "movie", "The Matrix"),
        )
        val expected = LocalTitleMatcher.match(
            spokenTitles = listOf("The Matrix"),
            candidates = candidates,
            includeMovies = true,
            includeTvShows = false,
        )

        val actual = LocalTitleMatcher.matchCancellable(
            spokenTitles = listOf("The Matrix"),
            candidates = candidates,
            includeMovies = true,
            includeTvShows = false,
        )

        assertEquals(expected, actual)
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
    fun aSpokenReleaseYearBreaksOtherwiseIdenticalTitleMatches() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "The Matrix 1999",
            candidates = listOf(
                candidate("matrix-2021", "movie", "The Matrix", releaseYear = 2021),
                candidate("matrix-1999", "movie", "The Matrix", releaseYear = 1999),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("matrix-1999", result.candidate.id)
    }

    @Test
    fun numericWordsThatArePartOfTheTitleAreNotTreatedAsReleaseYears() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Blade Runner 2049",
            candidates = listOf(
                candidate("blade-runner-2049", "movie", "Blade Runner 2049", releaseYear = 2017),
                candidate("blade-runner", "movie", "Blade Runner", releaseYear = 1982),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        assertIs<LocalTitleMatch.Found>(result)
        assertEquals("blade-runner-2049", result.candidate.id)
    }

    @Test
    fun `distinctive sequel prefix is offered for confirmation instead of rejected`() {
        val result = LocalTitleMatcher.match(
            spokenTitle = "Spider-Man",
            candidates = listOf(
                candidate("brand-new-day", "movie", "Spider-Man: Brand New Day"),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        val choices = assertIs<LocalTitleMatch.Ambiguous>(result)
        assertEquals(1, choices.candidates.size)
        assertEquals("brand-new-day", choices.candidates.single().candidate.id)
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
        assertEquals(
            candidate.normalizedSearchTitleVariants.map(LocalTitleMatcher::orderedWords),
            candidate.normalizedSearchTitleVariantWords,
        )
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
    fun `prefix suggestions are bounded to a manageable chooser size`() {
        val candidates = (1..12).map { number ->
            candidate(
                id = "spider-man-$number",
                type = "movie",
                title = "Spider-Man: Chapter $number",
            )
        }

        val result = LocalTitleMatcher.match(
            spokenTitle = "Spider-Man",
            candidates = candidates,
            includeMovies = true,
            includeTvShows = false,
        )

        val choices = assertIs<LocalTitleMatch.Ambiguous>(result)
        assertEquals(8, choices.candidates.size)
    }

    @Test
    fun `short prefixes require confirmation while weak and reordered queries stay rejected`() {
        val cases = listOf(
            "Dune" to LocalTitleCandidate("dune-two", "movie", "Dune Part Two"),
            "The Matrix" to LocalTitleCandidate("matrix-reloaded", "movie", "The Matrix Reloaded"),
            "Rings Lord" to LocalTitleCandidate("lotr", "movie", "The Lord of the Rings"),
            "Up" to LocalTitleCandidate("up-in-the-air", "movie", "Up in the Air"),
        )

        cases.forEach { (spokenTitle, candidate) ->
            val result = LocalTitleMatcher.match(
                spokenTitle = spokenTitle,
                candidates = listOf(candidate),
                includeMovies = true,
                includeTvShows = true,
            )
            if (spokenTitle == "The Matrix") {
                val choices = assertIs<LocalTitleMatch.Ambiguous>(result)
                assertEquals("matrix-reloaded", choices.candidates.single().candidate.id)
            } else {
                assertEquals(LocalTitleMatch.NoMatch, result, "Unexpected match for $spokenTitle")
            }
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
    fun fuzzyMatcherAcceptsOneAdjacentTranspositionAsOneEdit() {
        assertEquals(916, LocalTitleMatcher.scoreTitle("interstlelar", "Interstellar"))
        assertIs<LocalTitleMatch.Found>(
            LocalTitleMatcher.match(
                spokenTitle = "interstlelar",
                candidates = listOf(candidate("interstellar", "movie", "Interstellar")),
                includeMovies = true,
                includeTvShows = false,
            ),
        )
    }

    @Test
    fun fuzzyMatcherStillRejectsTwoAdjacentTranspositionsBeyondTheBound() {
        assertEquals(null, LocalTitleMatcher.scoreTitle("interstlealr", "Interstellar"))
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
        assertEquals(
            0.99f,
            rankVoiceSearchTranscriptQuality(
                listOf(
                    VoiceSearchTranscriptAlternative("The Matrix", 0.20f),
                    VoiceSearchTranscriptAlternative("The Office", 0.80f),
                    VoiceSearchTranscriptAlternative("the matrix!", 0.99f),
                ),
            ).first().confidence,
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
    fun similarlyRankedWeakMatchesDoNotOpenAChooser() {
        val result = LocalTitleMatcher.match(
            spokenTitles = listOf("King"),
            transcriptConfidenceScores = listOf(0f),
            candidates = listOf(
                candidate("king-of", "movie", "King of"),
                candidate("king-in", "movie", "King in"),
            ),
            includeMovies = true,
            includeTvShows = false,
        )

        assertEquals(LocalTitleMatch.NoMatch, result)
    }

    private data class EvaluationCase(
        val id: String,
        val title: String,
        val type: String,
        val spokenForm: String,
        val aliases: List<String>,
    )

    @Test
    fun curatedRealTitleCorpusCoversFortyThreeMovieAndSeriesTitles() {
        val corpus = listOf(
            EvaluationCase("arrival", "Arrival", "movie", "Arrival", listOf()),
            EvaluationCase("interstellar", "Interstellar", "movie", "Interstellar", listOf()),
            EvaluationCase("oppenheimer", "Oppenheimer", "movie", "Oppenheimer", listOf()),
            EvaluationCase("grand-budapest", "The Grand Budapest Hotel", "movie", "Grand Budapest Hotel", listOf()),
            EvaluationCase("everything-everywhere", "Everything Everywhere All at Once", "movie", "Everything Everywhere All at Once", listOf()),
            EvaluationCase("spider-verse-1", "Spider-Man: Into the Spider-Verse", "movie", "Into the Spider Verse", listOf()),
            EvaluationCase("spider-verse-2", "Spider-Man: Across the Spider-Verse", "movie", "Across the Spider Verse", listOf()),
            EvaluationCase("no-country", "No Country for Old Men", "movie", "No Country for Old Men", listOf()),
            EvaluationCase("there-will-be-blood", "There Will Be Blood", "movie", "There Will Be Blood", listOf()),
            EvaluationCase("social-network", "The Social Network", "movie", "Social Network", listOf()),
            EvaluationCase("dark-knight", "The Dark Knight", "movie", "Dark Knight", listOf()),
            EvaluationCase("mad-max", "Mad Max: Fury Road", "movie", "Mad Max Fury Road", listOf()),
            EvaluationCase("quiet-place", "A Quiet Place", "movie", "Quiet Place", listOf()),
            EvaluationCase("banshees", "The Banshees of Inisherin", "movie", "Banshees of Inisherin", listOf()),
            EvaluationCase("quiet-girl", "An Cailín Ciúin", "movie", "The Quiet Girl", listOf("The Quiet Girl")),
            EvaluationCase("money-heist", "La Casa de Papel", "series", "Money Heist", listOf("Money Heist")),
            EvaluationCase("squid-game", "Squid Game", "series", "Squid Game", listOf()),
            EvaluationCase("breaking-bad", "Breaking Bad", "series", "Breaking Bad", listOf()),
            EvaluationCase("better-call-saul", "Better Call Saul", "series", "Better Call Saul", listOf()),
            EvaluationCase("the-bear", "The Bear", "series", "The Bear", listOf()),
            EvaluationCase("only-murders", "Only Murders in the Building", "series", "Only Murders in the Building", listOf()),
            EvaluationCase("stranger-things", "Stranger Things", "series", "Stranger Things", listOf()),
            EvaluationCase("the-office", "The Office", "series", "Office", listOf()),
            EvaluationCase("derry-girls", "Derry Girls", "series", "Derry Girls", listOf()),
            EvaluationCase("game-of-thrones", "Game of Thrones", "series", "Game of Thrones", listOf()),
            EvaluationCase("house-dragon", "House of the Dragon", "series", "House of the Dragon", listOf()),
            EvaluationCase("last-of-us", "The Last of Us", "series", "Last of Us", listOf()),
            EvaluationCase("severance", "Severance", "series", "Severance", listOf()),
            EvaluationCase("dark", "Dark", "series", "Dark", listOf()),
            EvaluationCase("lupin", "Lupin", "series", "Lupin", listOf()),
            EvaluationCase("queens-gambit", "The Queen's Gambit", "series", "Queens Gambit", listOf()),
            EvaluationCase("fleabag", "Fleabag", "series", "Fleabag", listOf()),
            EvaluationCase("sherlock", "Sherlock", "series", "Sherlock", listOf()),
            EvaluationCase("chernobyl", "Chernobyl", "series", "Chernobyl", listOf()),
            EvaluationCase("peaky-blinders", "Peaky Blinders", "series", "Peaky Blinders", listOf()),
            EvaluationCase("succession", "Succession", "series", "Succession", listOf()),
            EvaluationCase("parks-rec", "Parks and Recreation", "series", "Parks and Recreation", listOf()),
            EvaluationCase("himym", "How I Met Your Mother", "series", "How I Met Your Mother", listOf()),
            EvaluationCase("good-place", "The Good Place", "series", "Good Place", listOf()),
            EvaluationCase("ted-lasso", "Ted Lasso", "series", "Ted Lasso", listOf()),
            EvaluationCase("avatar-airbender", "Avatar: The Last Airbender", "series", "Avatar The Last Airbender", listOf()),
            EvaluationCase("arcane", "Arcane", "series", "Arcane", listOf()),
            EvaluationCase("blue-eye-samurai", "Blue Eye Samurai", "series", "Blue Eye Samurai", listOf())
        )
        val candidates = corpus.map { entry ->
            candidate(
                id = entry.id,
                type = entry.type,
                title = entry.title,
                alternateTitles = entry.aliases,
            )
        }

        assertEquals(43, corpus.size)
        corpus.forEach { entry ->
            val result = LocalTitleMatcher.match(
                spokenTitle = entry.spokenForm,
                candidates = candidates,
                includeMovies = true,
                includeTvShows = true,
            )
            val found = assertIs<LocalTitleMatch.Found>(
                result,
                "Expected '${entry.spokenForm}' to identify '${entry.title}'",
            )
            assertEquals(entry.id, found.candidate.id, "Wrong result for '${entry.spokenForm}'")
        }
    }

    @Test
    fun ambiguousSameNameMovieVersionsCollapseToTheMostCompleteRecentRelease() {
        val older = candidate("1977", "movie", "Spider-Man", releaseYear = 1977)
        val newer = candidate("2002", "movie", "Spider-Man", releaseYear = 2002).copy(
            imdbRating = "7.4",
            logoUrl = "https://image.test/spider-man-logo.png",
            artworkUrl = "https://image.test/spider-man-poster.jpg",
        )

        val result = LocalTitleMatcher.match(
            spokenTitle = "Spider-Man",
            candidates = listOf(older, newer),
            includeMovies = true,
            includeTvShows = false,
        )

        val found = assertIs<LocalTitleMatch.Found>(result)
        assertEquals("2002", found.candidate.id)
    }

    @Test
    fun anExplicitSpokenYearStillSelectsTheRequestedSameNameRelease() {
        val candidates = listOf(
            candidate("1977", "movie", "Spider-Man", releaseYear = 1977),
            candidate("2002", "movie", "Spider-Man", releaseYear = 2002),
        )

        val result = LocalTitleMatcher.match(
            spokenTitle = "Spider-Man 1977",
            candidates = candidates,
            includeMovies = true,
            includeTvShows = false,
        )

        val found = assertIs<LocalTitleMatch.Found>(result)
        assertEquals("1977", found.candidate.id)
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

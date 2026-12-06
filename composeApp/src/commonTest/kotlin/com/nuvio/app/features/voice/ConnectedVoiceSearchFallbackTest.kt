package com.nuvio.app.features.voice

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.voiceSearchProviderKey
import com.nuvio.app.features.addons.prioritizeMetaManifestsForVoiceSearchProvider
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.servers.ServerItemRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectedVoiceSearchFallbackTest {
    @Test
    fun duplicateCandidatesMergeMissingArtworkAndDisplayMetadata() {
        val base = candidate("arrival", "movie", "Arrival", "Cinemeta")
            .copy(sourceIdentity = "same-source")
        val enriched = base.copy(
            artworkUrl = "poster",
            artworkFallbackUrls = listOf("landscape"),
            releaseYear = 2016,
            imdbRating = "7.9",
            logoUrl = "official-logo",
        )

        val merged = mergeVoiceSearchCandidates(listOf(listOf(base), listOf(enriched))).single()

        assertEquals("poster", merged.artworkUrl)
        assertEquals(listOf("landscape"), merged.artworkFallbackUrls)
        assertEquals(2016, merged.releaseYear)
        assertEquals("7.9", merged.imdbRating)
        assertEquals("official-logo", merged.logoUrl)
    }


    @Test
    fun catalogPreviewArtworkIsCarriedIntoChooserCandidate() {
        val preview = MetaPreview(
            id = "godzilla",
            type = "movie",
            name = "Godzilla",
            poster = "https://image.test/poster.jpg",
            banner = "https://image.test/banner.jpg",
            landscapePoster = "https://image.test/landscape.jpg",
            alternateTitles = listOf("Gojira"),
        )

        val candidate = preview.toVoiceSearchCandidate("Cinemeta")

        assertEquals("https://image.test/poster.jpg", candidate.artworkUrl)
        assertEquals(
            listOf("https://image.test/landscape.jpg", "https://image.test/banner.jpg"),
            candidate.artworkFallbackUrls,
        )
        assertEquals(listOf("Gojira"), candidate.alternateTitles)
    }


    @Test
    fun connectedSearchUsesConfirmedReleaseYearToDisambiguateSameTitle() {
        val scored = scoreConnectedVoiceSearchCandidates(
            spokenTitle = "The Matrix 1999",
            transcriptConfidence = null,
            candidates = listOf(
                candidate("matrix-2021", "movie", "The Matrix", "Cinemeta")
                    .copy(releaseYear = 2021),
                candidate("matrix-1999", "movie", "The Matrix", "Cinemeta")
                    .copy(releaseYear = 1999),
            ),
        )

        assertEquals(listOf("matrix-1999"), scored.map { it.mediaId })
    }

    @Test
    fun connectedSearchMatchesMetadataBackedAlternateTitles() {
        val scored = scoreConnectedVoiceSearchCandidates(
            "Lord Rings",
            null,
            listOf(
                candidate("1", "movie", "The Lord of the Rings", "Cinemeta")
                    .copy(alternateTitles = listOf("Lord Rings")),
            ),
        )

        assertEquals(1, scored.size)
        assertEquals(1_000, scored.single().score)
    }


    @Test
    fun connectedCandidateRankingUsesConfidenceAsABoundedTieBreaker() {
        val lowConfidence = scoreConnectedVoiceSearchCandidates(
            "The Matrix",
            0.10f,
            listOf(candidate("1", "movie", "The Matrix", "Cinemeta")),
        ).single()
        val highConfidence = scoreConnectedVoiceSearchCandidates(
            "The Matrix",
            0.95f,
            listOf(candidate("1", "movie", "The Matrix", "Cinemeta")),
        ).single()

        assertTrue(highConfidence.score > lowConfidence.score)
        assertEquals(999, highConfidence.score)
    }


    @Test
    fun highTranscriptConfidenceCannotOverrideStrongerTitleEvidence() {
        val exactLowConfidence = scoreConnectedVoiceSearchCandidates(
            "Lord Rings",
            0.0f,
            listOf(candidate("1", "movie", "Lord Rings", "Cinemeta")),
        ).single()
        val functionWordMatchHighConfidence = scoreConnectedVoiceSearchCandidates(
            "Lord Rings",
            1.0f,
            listOf(candidate("2", "movie", "The Lord of the Rings", "Cinemeta")),
        ).single()

        assertTrue(exactLowConfidence.score > functionWordMatchHighConfidence.score)
    }

    @Test
    fun mediaTypeFilterDoesNotLeakDisabledCategories() {
        assertTrue(isMediaTypeEnabled("movie", includeMovies = true, includeTvShows = false))
        assertFalse(isMediaTypeEnabled("series", includeMovies = true, includeTvShows = false))
        assertFalse(isMediaTypeEnabled("movie", includeMovies = false, includeTvShows = true))
        assertTrue(isMediaTypeEnabled("tv", includeMovies = false, includeTvShows = true))
        assertFalse(isMediaTypeEnabled("person", includeMovies = true, includeTvShows = true))
    }

    @Test
    fun mediaTypeAliasesAreCanonicalizedForDeduplication() {
        assertEquals("series", normalizeVoiceSearchMediaType("TV Show"))
        assertEquals("movie", normalizeVoiceSearchMediaType("Film"))
        assertEquals(null, normalizeVoiceSearchMediaType("person"))
    }

    @Test
    fun providerSpecificIdsDoNotCollapseAcrossDifferentSources() {
        val local = candidate("1", "movie", "Dune", "On this device")
        val addonDuplicate = candidate("1", "film", "Dune", "Addon A")
        val addonSeries = candidate("1", "series", "Dune", "Addon B")

        val merged = mergeVoiceSearchCandidates(
            listOf(listOf(local), listOf(addonDuplicate, addonSeries)),
        )

        assertEquals(
            listOf(local, addonDuplicate.copy(mediaType = "movie"), addonSeries.copy(mediaType = "series")),
            merged,
        )
    }

    @Test
    fun sameTitleAcrossLocalAndConnectedSourcesCollapsesAndKeepsMergedArtwork() {
        val local = candidate("1", "movie", "Dune", "On this device").copy(score = 1_000)
        val connected = candidate("1", "movie", "Dune", "Cinemeta").copy(
            score = 950,
            artworkUrl = "https://image.test/dune-landscape.jpg",
        )

        val ranked = rankVoiceSearchCandidates(listOf(listOf(local), listOf(connected)))

        assertEquals(1, ranked.size)
        assertEquals("On this device", ranked.single().sourceLabel)
        assertEquals("https://image.test/dune-landscape.jpg", ranked.single().artworkUrl)
    }

    @Test
    fun mergedResultsAreCappedAcrossAllSources() {
        val firstSource = (1..40).map { candidate("$it", "movie", "Movie $it", "Source A") }
        val secondSource = (41..80).map { candidate("$it", "series", "Series $it", "Source B") }

        val merged = mergeVoiceSearchCandidates(
            listOf(firstSource, secondSource),
            maximumResults = 50,
        )

        assertEquals(50, merged.size)
        assertEquals("40", merged[39].mediaId)
        assertEquals("41", merged[40].mediaId)
    }

    @Test
    fun ambiguousSpiderManQueryPrefersEnrichedModernMovieButKeepsDistinctWorks() {
        val olderMovie = candidate("1977", "movie", "Spider-Man", "Archive")
            .copy(score = 1_000, releaseYear = 1977)
        val modernMovie = candidate("2002", "film", "Spider-Man", "Cinemeta")
            .copy(
                score = 1_000,
                releaseYear = 2002,
                imdbRating = "7.4",
                logoUrl = "https://image.test/spider-man-logo.png",
                artworkUrl = "https://image.test/spider-man-poster.jpg",
            )
        val oldSeries = candidate("1978", "series", "Spider-Man", "TV Archive")
            .copy(score = 1_000, releaseYear = 1978)
        val sequel = candidate("2004", "movie", "Spider-Man 2", "Cinemeta")
            .copy(score = 900, releaseYear = 2004)

        val ranked = rankVoiceSearchCandidates(
            listOf(listOf(olderMovie, oldSeries), listOf(modernMovie, sequel)),
        )

        assertEquals(listOf("2002", "1978", "2004"), ranked.map { it.mediaId })
        assertEquals("7.4", ranked.first().imdbRating)
        assertEquals("https://image.test/spider-man-logo.png", ranked.first().logoUrl)
    }

    @Test
    fun explicitYearKeepsSameTitleReleaseVariantsAvailable() {
        val older = candidate("1977", "movie", "Spider-Man", "Archive")
            .copy(score = 1_025, releaseYear = 1977)
        val newer = candidate("2002", "movie", "Spider-Man", "Cinemeta")
            .copy(score = 1_000, releaseYear = 2002)

        val ranked = rankVoiceSearchCandidates(
            sources = listOf(listOf(older, newer)),
            preserveReleaseVariants = true,
        )

        assertEquals(listOf("1977", "2002"), ranked.map { it.mediaId })
    }

    @Test
    fun connectedPreviewUsesAnExplicitlySourcedImdbRating() {
        val preview = MetaPreview(
            id = "spider-man",
            type = "movie",
            name = "Spider-Man",
            externalRatings = listOf(
                com.nuvio.app.features.details.MetaExternalRating(source = "IMDb", value = 7.4),
            ),
        )

        assertEquals("7.4", preview.toVoiceSearchCandidate("Cinemeta").imdbRating)
    }

    @Test
    fun connectedResultsAreScoredAndUnrelatedProviderNoiseIsDropped() {
        val scored = scoreConnectedVoiceSearchCandidates(
            "The Matrix!",
            null,
            listOf(
                candidate("exact", "movie", "The Matrix", "Addon A"),
                candidate("sequel", "movie", "The Matrix Reloaded", "Addon B"),
                candidate("noise", "movie", "Interstellar", "Addon C"),
            ),
        )

        assertEquals(listOf("exact", "sequel"), scored.map { it.mediaId })
        assertEquals(listOf(1_000, 900), scored.map { it.score })
    }


    @Test
    fun localTitleMatchingSkipsFunctionWordsButRejectsIncompleteSequelPrefixes() {
        assertEquals(950, LocalTitleMatcher.scoreTitle("Lord Rings", "The Lord of the Rings"))
        assertEquals(null, LocalTitleMatcher.scoreTitle("Lord Rings", "Lord Rings Again"))
        assertEquals(null, LocalTitleMatcher.scoreTitle("Matrix", "Matrix Reloaded"))
    }

    @Test
    fun connectedSearchUsesAlternateTitleAndReleaseYearWithPreparedQuery() {
        val scored = scoreConnectedVoiceSearchCandidates(
            spokenTitle = "Quiet Girl 2022",
            transcriptConfidence = 0.9f,
            candidates = listOf(
                candidate("quiet-girl", "movie", "An Cailín Ciúin", "Cinemeta").copy(
                    alternateTitles = listOf("The Quiet Girl"),
                    releaseYear = 2022,
                ),
                candidate("other", "movie", "The Quiet Girl", "Another provider").copy(
                    releaseYear = 2019,
                ),
            ),
        )

        assertEquals(listOf("quiet-girl"), scored.map { it.mediaId })
    }

    @Test
    fun connectedSearchMatchesTitlesWhenSpokenQueryOmitsLeadingArticle() {
        val scored = scoreConnectedVoiceSearchCandidates(
            "Hunger Games",
            null,
            listOf(candidate("1", "movie", "The Hunger Games", "Cinemeta")),
        )

        assertEquals(1, scored.size)
        assertEquals(1_000, scored.single().score)
    }

    @Test
    fun combinedChoicesRankByTitleRelevanceBeforeProviderOrder() {
        val weakFirst = candidate("weak", "movie", "The Matrix Reloaded", "Addon A").copy(score = 930)
        val exactSecond = candidate("exact", "movie", "The Matrix", "On this device").copy(score = 1_000)
        val ranked = rankVoiceSearchCandidates(
            sources = listOf(listOf(weakFirst), listOf(exactSecond)),
        )

        assertEquals(listOf("exact", "weak"), ranked.map { it.mediaId })
        assertEquals(listOf(1_000, 930), ranked.map { it.score })
    }

    @Test
    fun duplicateCandidateKeepsItsHighestRankedSource() {
        val lower = candidate("1", "movie", "Dune", "Addon A").copy(score = 900)
        val higher = candidate("1", "film", "Dune", "Addon A").copy(score = 1_000)
        val ranked = rankVoiceSearchCandidates(listOf(listOf(lower), listOf(higher)))

        assertEquals(1, ranked.size)
        assertEquals("Addon A", ranked.single().sourceLabel)
        assertEquals(1_000, ranked.single().score)
    }


    @Test
    fun identicalProviderIdsFromDifferentAddonsRemainSeparateCandidates() {
        val first = candidate("tt123", "movie", "Example Film", "Addon One")
        val second = candidate("tt123", "movie", "Unrelated Film", "Addon Two")

        val ranked = rankVoiceSearchCandidates(listOf(listOf(first), listOf(second)))

        assertEquals(2, ranked.size)
        assertTrue(ranked[0].identity != ranked[1].identity)
    }





    @Test
    fun serverNativeIdsAreScopedToTheirConnectionWhileCatalogIdsKeepProviderPins() {
        val native = MetaPreview(id = "shared-id", type = "movie", name = "Server title")
            .withServerVoiceSearchIdentity("server-a")
        val catalog = MetaPreview(
            id = "tt123",
            type = "movie",
            name = "Catalog title",
            preferredMetaProviderKey = "provider-key",
        ).withServerVoiceSearchIdentity("server-a")
        val tmdb = MetaPreview(id = "tmdb:123", type = "movie", name = "TMDB title")
            .withServerVoiceSearchIdentity("server-a")

        assertEquals(ServerItemRef("server-a", "shared-id").encode(), native.id)
        assertEquals("provider-key", catalog.preferredMetaProviderKey)
        assertEquals("tt123", catalog.id)
        assertEquals("tmdb:123", tmdb.id)
    }

    @Test
    fun providerKeyIsStableDistinctAndDoesNotExposeManifestUrl() {
        val first = manifest("catalog", "https://provider-one.test/manifest.json?token=secret")
        val second = manifest("catalog", "https://provider-two.test/manifest.json?token=secret")

        val firstKey = first.voiceSearchProviderKey()

        assertEquals(firstKey, first.voiceSearchProviderKey())
        assertTrue(firstKey != second.voiceSearchProviderKey())
        assertFalse(firstKey.contains("provider-one"))
        assertFalse(firstKey.contains("secret"))
    }

    @Test
    fun preferredMetaProviderIsPrioritizedWithoutDroppingCompatibleFallbacks() {
        val first = manifest("catalog", "https://provider-one.test/manifest.json")
        val second = manifest("catalog", "https://provider-two.test/manifest.json")
        val providers = listOf(first, second)

        assertEquals(
            listOf(second, first),
            providers.prioritizeMetaManifestsForVoiceSearchProvider(second.voiceSearchProviderKey()),
        )
        assertEquals(
            providers,
            providers.prioritizeMetaManifestsForVoiceSearchProvider("missing-provider"),
        )
    }

    @Test
    fun identicalMediaIdsFromDistinctStableProvidersRemainDistinctEvenWhenLabelsMatch() {
        val first = candidate("tt123", "movie", "Example Film", "Catalog")
            .copy(sourceIdentity = "addon:provider-a")
        val second = candidate("tt123", "movie", "Unrelated Film", "Catalog")
            .copy(sourceIdentity = "addon:provider-b")

        val merged = mergeVoiceSearchCandidates(listOf(listOf(first, second)))

        assertEquals(2, merged.size)
        assertTrue(merged[0].identity != merged[1].identity)
    }

    @Test
    fun transcriptAlternativesAreInterleavedInsteadOfExhaustingTheFirstHypothesis() {
        assertEquals(
            listOf("primary-addon-1", "alternate-addon-1", "primary-addon-2", "alternate-addon-2"),
            interleaveVoiceSearchAlternatives(
                listOf(
                    listOf("primary-addon-1", "primary-addon-2"),
                    listOf("alternate-addon-1", "alternate-addon-2"),
                ),
            ),
        )
    }

    @Test
    fun connectedRequestBudgetReservesCapacityForServersAndRedistributesUnusedSlots() {
        assertEquals(16 to 16, connectedVoiceSearchRequestBudgets(100, 100))
        assertEquals(4 to 28, connectedVoiceSearchRequestBudgets(4, 100))
        assertEquals(32 to 0, connectedVoiceSearchRequestBudgets(100, 0))
        assertEquals(0 to 32, connectedVoiceSearchRequestBudgets(0, 100))
    }


    private fun manifest(id: String, transportUrl: String) = AddonManifest(
        id = id,
        name = id,
        description = "",
        version = "1",
        resources = listOf(AddonResource("meta", listOf("movie"))),
        types = listOf("movie"),
        transportUrl = transportUrl,
    )

    private fun candidate(id: String, type: String, title: String, source: String) =
        VoiceSearchCandidate(
            mediaId = id,
            mediaType = type,
            title = title,
            sourceLabel = source,
            score = 0,
        )
}

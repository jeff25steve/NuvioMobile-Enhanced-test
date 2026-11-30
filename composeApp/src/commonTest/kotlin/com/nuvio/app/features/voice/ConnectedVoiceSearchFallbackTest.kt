package com.nuvio.app.features.voice

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectedVoiceSearchFallbackTest {
    @Test
    fun catalogPreviewArtworkIsCarriedIntoChooserCandidate() {
        val preview = MetaPreview(
            id = "godzilla",
            type = "movie",
            name = "Godzilla",
            poster = "https://image.test/poster.jpg",
            banner = "https://image.test/banner.jpg",
            landscapePoster = "https://image.test/landscape.jpg",
        )

        val candidate = preview.toVoiceSearchCandidate("Cinemeta")

        assertEquals("https://image.test/landscape.jpg", candidate.artworkUrl)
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
    fun mergedResultsDeduplicateByCanonicalTypeAndIdAndPreserveSourceOrder() {
        val local = candidate("1", "movie", "Dune", "On this device")
        val addonDuplicate = candidate("1", "film", "Dune", "Addon A")
        val addonSeries = candidate("1", "series", "Dune", "Addon B")

        val merged = mergeVoiceSearchCandidates(
            listOf(listOf(local), listOf(addonDuplicate, addonSeries)),
        )

        assertEquals(listOf(local, addonSeries.copy(mediaType = "series")), merged)
    }

    @Test
    fun duplicateCandidateKeepsAvailableArtworkWhenLocalCopyHasNone() {
        val local = candidate("1", "movie", "Dune", "On this device").copy(score = 1_000)
        val connected = candidate("1", "movie", "Dune", "Cinemeta").copy(
            score = 950,
            artworkUrl = "https://image.test/dune-landscape.jpg",
        )

        val merged = rankVoiceSearchCandidates(listOf(listOf(local), listOf(connected)))

        assertEquals(1, merged.size)
        assertEquals("https://image.test/dune-landscape.jpg", merged.single().artworkUrl)
        assertEquals("On this device", merged.single().sourceLabel)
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
    fun connectedResultsAreScoredAndUnrelatedProviderNoiseIsDropped() {
        val scored = scoreConnectedVoiceSearchCandidates(
            "The Matrix!",
            listOf(
                candidate("exact", "movie", "The Matrix", "Addon A"),
                candidate("sequel", "movie", "The Matrix Reloaded", "Addon B"),
                candidate("noise", "movie", "Interstellar", "Addon C"),
            ),
        )

        assertEquals(listOf("exact", "sequel"), scored.map { it.mediaId })
        assertEquals(listOf(1_000, 930), scored.map { it.score })
    }

    @Test
    fun connectedSearchMatchesTitlesWhenSpokenQueryOmitsLeadingArticle() {
        val scored = scoreConnectedVoiceSearchCandidates(
            "Hunger Games",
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
        val higher = candidate("1", "film", "Dune", "On this device").copy(score = 1_000)
        val ranked = rankVoiceSearchCandidates(listOf(listOf(lower), listOf(higher)))

        assertEquals(1, ranked.size)
        assertEquals("On this device", ranked.single().sourceLabel)
        assertEquals(1_000, ranked.single().score)
    }

    private fun candidate(id: String, type: String, title: String, source: String) =
        VoiceSearchCandidate(
            mediaId = id,
            mediaType = type,
            title = title,
            sourceLabel = source,
            score = 0,
        )
}

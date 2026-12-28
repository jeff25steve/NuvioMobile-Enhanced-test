package com.nuvio.app.features.details.components

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EpisodeArtworkFallbackTest {
    @Test
    fun candidatesKeepKnownArtworkPriorityAndExactDistinctUrls() {
        val primary = "https://example.invalid/episode?signature=A"
        val poster = "https://example.invalid/episode?signature=B"
        assertEquals(listOf(primary, poster), episodeArtworkCandidates(primary, listOf(primary, poster)))
        assertEquals(listOf("poster"), episodeArtworkCandidates(null, listOf("  ", "poster")))
        assertEquals(listOf("thumb", "background", "poster"), episodeArtworkCandidates("thumb", listOf("background", "poster")))
        assertEquals(emptyList(), episodeArtworkCandidates("", listOf(null, " ")))
    }

    @Test
    fun onlyCurrentActualFailureAdvancesAndExhaustionUsesPlaceholder() {
        val candidates = episodeArtworkCandidates("thumb", listOf("background", "poster"))
        val failure = IllegalStateException("synthetic image error")
        assertEquals(0, nextEpisodeArtworkIndex(candidates, 0, 0, "thumb", CancellationException("cancelled")))
        val background = nextEpisodeArtworkIndex(candidates, 0, 0, "thumb", failure)
        assertEquals("background", candidates.getOrNull(background))
        assertEquals(background, nextEpisodeArtworkIndex(candidates, background, 0, "thumb", failure))
        val poster = nextEpisodeArtworkIndex(candidates, background, background, "background", failure)
        assertEquals("poster", candidates.getOrNull(poster))
        assertEquals(poster, nextEpisodeArtworkIndex(candidates, poster, background, "background", failure))
        val exhausted = nextEpisodeArtworkIndex(candidates, poster, poster, "poster", failure)
        assertNull(candidates.getOrNull(exhausted))
        assertEquals(exhausted, nextEpisodeArtworkIndex(candidates, exhausted, poster, "poster", failure))
        assertEquals(exhausted, nextEpisodeArtworkIndex(candidates, exhausted, exhausted, "poster", failure))
    }

    @Test
    fun oldRequestDataThroughReplacementListenerCannotAdvanceCurrentCandidate() {
        val candidates = episodeArtworkCandidates("https://example.invalid/episode?signature=B", listOf("background", "poster"))
        val failure = IllegalStateException("synthetic late error")
        assertEquals(0, nextEpisodeArtworkIndex(candidates, 0, 0, "https://example.invalid/episode?signature=A", failure))
        assertEquals(0, nextEpisodeArtworkIndex(candidates, 0, 0, Any(), failure))
        assertEquals(1, nextEpisodeArtworkIndex(candidates, 0, 0, candidates.first(), failure))
    }

}

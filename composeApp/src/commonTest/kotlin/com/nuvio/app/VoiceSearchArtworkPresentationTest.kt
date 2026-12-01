package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchArtworkPresentationTest {
    @Test
    fun missingArtworkShowsTheMediaTypeFallbackWithoutLoading() {
        assertEquals(
            VoiceSearchArtworkPresentation(showImage = false, showProgress = false, showFallback = true),
            voiceSearchArtworkPresentation(VoiceSearchArtworkLoadState.Missing),
        )
    }

    @Test
    fun loadingArtworkShowsProgressUntilTheRequestCompletes() {
        assertEquals(
            VoiceSearchArtworkPresentation(showImage = true, showProgress = true, showFallback = false),
            voiceSearchArtworkPresentation(VoiceSearchArtworkLoadState.Loading),
        )
    }

    @Test
    fun successfulArtworkRemovesProgressAndFallback() {
        assertEquals(
            VoiceSearchArtworkPresentation(showImage = true, showProgress = false, showFallback = false),
            voiceSearchArtworkPresentation(VoiceSearchArtworkLoadState.Loaded),
        )
    }

    @Test
    fun failedPosterRequestsAdvanceThroughDistinctFallbackArtBeforeShowingAnIcon() {
        val urls = listOf(
            "https://images.example/landscape.jpg",
            "https://images.example/banner.jpg",
            "https://images.example/poster.jpg",
        )

        assertEquals(1, nextVoiceSearchArtworkIndex(urls, 0))
        assertEquals(2, nextVoiceSearchArtworkIndex(urls, 1))
        assertEquals(null, nextVoiceSearchArtworkIndex(urls, 2))
    }

    @Test
    fun posterFallbackSequenceHandlesEmptyAndDuplicateUrls() {
        assertEquals(null, nextVoiceSearchArtworkIndex(emptyList(), 0))
        assertEquals(null, nextVoiceSearchArtworkIndex(listOf("only"), 0))
        assertEquals(1, nextVoiceSearchArtworkIndex(listOf("first", "second"), 0))
    }

    @Test
    fun failedArtworkStopsTheRequestAndFallsBackToTheMovieOrSeriesIcon() {
        assertEquals(
            VoiceSearchArtworkPresentation(showImage = false, showProgress = false, showFallback = true),
            voiceSearchArtworkPresentation(VoiceSearchArtworkLoadState.Failed),
        )
    }
}

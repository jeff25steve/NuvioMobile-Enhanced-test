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
    fun failedArtworkFallsBackToTheMovieOrSeriesIcon() {
        assertEquals(
            VoiceSearchArtworkPresentation(showImage = true, showProgress = false, showFallback = true),
            voiceSearchArtworkPresentation(VoiceSearchArtworkLoadState.Failed),
        )
    }
}

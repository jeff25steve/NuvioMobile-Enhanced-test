package com.nuvio.app.features.voice

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSearchArtworkHandoffTest {
    @Test fun usesTheCurrentlyDisplayedFallbackPoster() = assertEquals("fallback.jpg", voiceSearchHandoffArtworkUrl("primary.jpg", listOf("fallback.jpg"), "fallback.jpg"))
    @Test fun rejectsArtworkOutsideTheCandidateArtworkSet() = assertEquals("primary.jpg", voiceSearchHandoffArtworkUrl("primary.jpg", listOf("fallback.jpg"), "unrelated.jpg"))
    @Test fun supportsCandidatesWithOnlyFallbackArtwork() = assertEquals("fallback.jpg", voiceSearchHandoffArtworkUrl(null, listOf("fallback.jpg"), "fallback.jpg"))
    @Test fun ignoresBlankArtworkUrls() = assertEquals("fallback.jpg", voiceSearchHandoffArtworkUrl("  ", listOf(" ", "fallback.jpg"), null))
}

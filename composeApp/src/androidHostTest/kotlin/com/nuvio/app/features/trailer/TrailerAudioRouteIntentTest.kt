package com.nuvio.app.features.trailer

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrailerAudioRouteIntentTest {
    @Test
    fun noisyRoutePauseSurvivesPresentationChangeAndRejectsLateResume() {
        val state = TrailerPlaybackState()
        val inline = state.presentationId
        state.onAudioRoutePlaybackIntentChanged(inline, requestedPlayback = false)
        assertFalse(state.playWhenReady)
        assertTrue(state.audioRoutePaused)

        state.changePresentation()
        assertFalse(state.playWhenReady)
        state.onAudioRoutePlaybackIntentChanged(inline, requestedPlayback = true)
        assertFalse(state.playWhenReady)

        state.onAudioRoutePlaybackIntentChanged(state.presentationId, requestedPlayback = true)
        assertTrue(state.playWhenReady)
        assertFalse(state.audioRoutePaused)
        state.onAudioRoutePlaybackIntentChanged(inline, requestedPlayback = false)
        assertTrue(state.playWhenReady)
    }

    @Test
    fun explicitTrailerToggleReopensLostRouteEvenBeforeSnapshotCatchesUp() {
        val state = TrailerPlaybackState()
        state.snapshot = state.snapshot.copy(isLoading = false, isPlaying = true)
        state.onAudioRoutePlaybackIntentChanged(state.presentationId, requestedPlayback = false)
        state.togglePlayback()
        assertTrue(state.playWhenReady)
        assertFalse(state.audioRoutePaused)
    }
}

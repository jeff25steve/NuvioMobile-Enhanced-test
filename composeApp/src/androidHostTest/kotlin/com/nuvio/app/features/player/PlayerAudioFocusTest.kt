package com.nuvio.app.features.player

import androidx.media3.common.Player
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerAudioFocusTest {
    @Test
    fun resumesAfterTransientLossWhenPlaybackWasActive() {
        val policy = AudioFocusResumePolicy()

        policy.onTransientLoss(wasPlaying = true)

        assertTrue(policy.consumeResumeOnGain())
        assertFalse(policy.consumeResumeOnGain())
    }

    @Test
    fun repeatedTransientLossAfterAutomaticPausePreservesOriginalResumeIntent() {
        val policy = AudioFocusResumePolicy()

        policy.onTransientLoss(wasPlaying = true)
        // The first loss pauses playback; a subsequent loss observes that paused state.
        policy.onTransientLoss(wasPlaying = false)

        assertTrue(policy.consumeResumeOnGain())
        assertFalse(policy.consumeResumeOnGain())
    }

    @Test
    fun manualPauseDuringTransientLossCancelsAutomaticResume() {
        val policy = AudioFocusResumePolicy()

        policy.onTransientLoss(wasPlaying = true)
        policy.onUserPause()

        assertFalse(policy.consumeResumeOnGain())
    }

    @Test
    fun noisyOutputPauseCancelsPendingResumeEvenWhenExoAlreadyPaused() {
        val policy = AudioFocusResumePolicy()
        policy.onTransientLoss(wasPlaying = true)
        policy.onExoPause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        // Another focus-loss callback while paused must not recreate intent.
        policy.onTransientLoss(wasPlaying = false)
        assertFalse(policy.consumeResumeOnGain())
    }

    @Test
    fun ordinaryExoPauseNotificationPreservesTransientResumeIntent() {
        val policy = AudioFocusResumePolicy()
        policy.onTransientLoss(wasPlaying = true)
        // The custom focus callback invokes ExoPlayer.pause(), a USER_REQUEST
        // notification; only an explicit user pause or noisy route cancels.
        policy.onExoPause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertTrue(policy.consumeResumeOnGain())
        assertFalse(policy.consumeResumeOnGain())
    }

    @Test
    fun noisyOutputPauseBlocksStaleLifecycleAndCompositionIntent() {
        val policy = AudioFocusResumePolicy()
        policy.onTransientLoss(wasPlaying = true)
        assertTrue(policy.onExoPause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY))
        assertFalse(policy.consumeResumeOnGain())
        policy.onTransientLoss(wasPlaying = true)
        policy.reset() // Audio focus reset/abandon is not a new play request.
        assertFalse(policy.consumeResumeOnGain())
        assertFalse(policy.resolveExoPlaybackIntent(requested = true))
        assertFalse(policy.resolveExoPlaybackIntent(requested = false))
        assertFalse(policy.resolveExoPlaybackIntent(requested = true)) // lifecycle/Party true is not explicit
        assertTrue(policy.onExoPlay(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
        assertTrue(policy.resolveExoPlaybackIntent(requested = true))
    }

    @Test
    fun explicitPlayerPlayReopensNoisyRouteButOtherReasonsDoNot() {
        val policy = AudioFocusResumePolicy()
        policy.onExoPause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        assertFalse(policy.onExoPlay(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS))
        assertFalse(policy.resolveExoPlaybackIntent(requested = true))
        assertTrue(policy.onExoPlay(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
        assertFalse(policy.onExoPlay(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
        assertTrue(policy.resolveExoPlaybackIntent(requested = true))
    }

    @Test
    fun noisyOutputWhileCommonIntentAlreadyPausedStillRequiresExplicitLocalPlay() {
        val policy = AudioFocusResumePolicy()
        policy.onExoPause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        assertFalse(policy.resolveExoPlaybackIntent(requested = false))
        assertFalse(policy.resolveExoPlaybackIntent(requested = true))
        assertTrue(policy.onExoPlay(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
        assertTrue(policy.resolveExoPlaybackIntent(requested = true))
    }

    @Test
    fun normalFocusPauseDoesNotAlterLifecycleOrCompositionRequest() {
        val policy = AudioFocusResumePolicy()
        policy.onTransientLoss(wasPlaying = true)
        assertFalse(policy.onExoPause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
        assertTrue(policy.resolveExoPlaybackIntent(requested = true))
        assertFalse(policy.resolveExoPlaybackIntent(requested = false))
        assertTrue(policy.consumeResumeOnGain())
    }

    @Test
    fun retiredPlaybackCannotChangeNewPlaybackRouteIntent() {
        val first = PlaybackKey("source", "episode", 1, 1)
        val second = first.copy(episodeNumber = 2)
        val owner = AudioRoutePlaybackOwner(1, 5L, "parent", "series", "episode", 1, 1)
        assertEquals(false, audioRouteIntentForCurrentPlayback(true, first, first.copy(), owner, owner.copy(), false))
        assertEquals(true, audioRouteIntentForCurrentPlayback(true, first, first.copy(), owner, owner.copy(), true))
        for (requested in listOf(false, true)) {
            assertNull(audioRouteIntentForCurrentPlayback(false, first, first, owner, owner, requested))
            assertNull(audioRouteIntentForCurrentPlayback(true, first, second, owner, owner, requested))
            assertNull(audioRouteIntentForCurrentPlayback(true, first, first, owner, owner.copy(profileId = 2), requested))
            assertNull(audioRouteIntentForCurrentPlayback(true, first, first, owner, owner.copy(launchId = 6L), requested))
            assertNull(audioRouteIntentForCurrentPlayback(true, first, first, owner, owner.copy(parentMetaId = "other"), requested))
        }
    }

    @Test
    fun remotePartyCannotOverrideTerminalLocalNoisyPause() {
        // Forced and ordinary remote play both reject; remote pause is still safe.
        assertNull(partyPlaybackIntent(paused = false, force = false, currentShouldPlay = false, routePaused = true))
        assertNull(partyPlaybackIntent(paused = false, force = true, currentShouldPlay = false, routePaused = true))
        assertEquals(false, partyPlaybackIntent(paused = true, force = true, currentShouldPlay = false, routePaused = true))
        // Preserve the established behavior when no output route was lost.
        assertEquals(true, partyPlaybackIntent(paused = false, force = false, currentShouldPlay = false, routePaused = false))
        assertEquals(true, partyPlaybackIntent(paused = false, force = true, currentShouldPlay = true, routePaused = false))
        assertNull(partyPlaybackIntent(paused = false, force = false, currentShouldPlay = true, routePaused = false))
    }

    @Test
    fun onlyDistinctKnownLaunchMayRestoreRetiredRouteDefault() {
        val retired = AudioRoutePlaybackOwner(1, 5L, "parent", "series", "episode", 1, 1)
        assertTrue(isNewAudioRoutePlaybackLaunch(retired, retired.copy(launchId = 6L)))
        assertFalse(isNewAudioRoutePlaybackLaunch(retired, retired.copy(parentMetaId = "other")))
        assertFalse(isNewAudioRoutePlaybackLaunch(retired, retired.copy(launchId = null)))
        assertFalse(isNewAudioRoutePlaybackLaunch(retired.copy(launchId = null), retired.copy(launchId = null)))
        assertFalse(isNewAudioRoutePlaybackLaunch(retired.copy(launchId = null), retired.copy(launchId = 6L)))
    }

    @Test
    fun automaticSourceOrEngineResetCannotReopenTerminalLaunchPause() {
        val owner = AudioRoutePlaybackOwner(1, 5L, "parent", "series", "episode", 1, 1)
        val initial = PlaybackKey("source", "episode", 1, 1, AndroidPlaybackEngine.ExoPlayer)
        val changed = initial.copy(sourceIdentity = "fallback", playbackEngine = AndroidPlaybackEngine.Libmpv)
        assertNull(audioRouteIntentForCurrentPlayback(true, initial, changed, owner, owner, true))
        assertFalse(routePlaybackRequest(requested = true, routePaused = true))
        assertFalse(routePlaybackRequest(requested = false, routePaused = true))
        assertTrue(routePlaybackRequest(requested = true, routePaused = false))
    }

    @Test
    fun transientLossWhileAlreadyPausedDoesNotScheduleResume() {
        val policy = AudioFocusResumePolicy()

        policy.onTransientLoss(wasPlaying = false)

        assertFalse(policy.consumeResumeOnGain())
    }

    @Test
    fun aNewPlayRequestResetsPreviousResumeIntent() {
        val policy = AudioFocusResumePolicy()

        policy.onTransientLoss(wasPlaying = true)
        policy.reset()

        assertFalse(policy.consumeResumeOnGain())
    }
}

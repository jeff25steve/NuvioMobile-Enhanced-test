package com.nuvio.app.features.player

import androidx.media3.common.Player
import kotlin.test.Test
import kotlin.test.assertFalse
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

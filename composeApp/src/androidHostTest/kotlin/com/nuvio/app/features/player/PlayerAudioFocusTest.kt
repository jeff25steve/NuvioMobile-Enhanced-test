package com.nuvio.app.features.player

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
    fun manualPauseDuringTransientLossCancelsAutomaticResume() {
        val policy = AudioFocusResumePolicy()

        policy.onTransientLoss(wasPlaying = true)
        policy.onUserPause()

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

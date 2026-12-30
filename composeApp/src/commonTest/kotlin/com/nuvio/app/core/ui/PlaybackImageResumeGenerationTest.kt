package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackImageResumeGenerationTest {
    @Test
    fun newPlaybackInvalidatesThePreviousDelayedResume() {
        val generation = PlaybackImageResumeGeneration()

        generation.beginPlayback()
        val previousResume = generation.captureForResume()
        assertTrue(generation.isCurrent(previousResume))

        generation.beginPlayback()

        assertFalse(generation.isCurrent(previousResume))
    }

    @Test
    fun currentPlaybackCanResumeAfterItsOwnExit() {
        val generation = PlaybackImageResumeGeneration()
        generation.beginPlayback()
        generation.beginPlayback()

        val currentResume = generation.captureForResume()

        assertTrue(generation.isCurrent(currentResume))
    }
}

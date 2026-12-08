package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerStillWatchingTest {
    @Test
    fun stillWatchingDefaultsOffAndUsesThreeEpisodeThreshold() {
        val settings = PlayerSettingsUiState()
        assertFalse(settings.stillWatchingEnabled)
        assertEquals(DEFAULT_STILL_WATCHING_EPISODE_THRESHOLD, settings.stillWatchingEpisodeThreshold)
    }

    @Test
    fun promptRequiresOptInAutoplayAiredEpisodeAndThreshold() {
        assertTrue(
            shouldEnterStillWatchingPrompt(
                stillWatchingEnabled = true,
                autoPlayNextEpisodeEnabled = true,
                nextEpisodeHasAired = true,
                consecutiveAutoPlayCount = 3,
                threshold = 3,
            ),
        )
        assertFalse(
            shouldEnterStillWatchingPrompt(
                stillWatchingEnabled = false,
                autoPlayNextEpisodeEnabled = true,
                nextEpisodeHasAired = true,
                consecutiveAutoPlayCount = 3,
                threshold = 3,
            ),
        )
        assertFalse(
            shouldEnterStillWatchingPrompt(
                stillWatchingEnabled = true,
                autoPlayNextEpisodeEnabled = false,
                nextEpisodeHasAired = true,
                consecutiveAutoPlayCount = 3,
                threshold = 3,
            ),
        )
        assertFalse(
            shouldEnterStillWatchingPrompt(
                stillWatchingEnabled = true,
                autoPlayNextEpisodeEnabled = true,
                nextEpisodeHasAired = false,
                consecutiveAutoPlayCount = 3,
                threshold = 3,
            ),
        )
        assertFalse(
            shouldEnterStillWatchingPrompt(
                stillWatchingEnabled = true,
                autoPlayNextEpisodeEnabled = true,
                nextEpisodeHasAired = true,
                consecutiveAutoPlayCount = 2,
                threshold = 3,
            ),
        )
    }

    @Test
    fun onlyAutomaticEpisodeSwitchesIncrementAndManualSwitchesResetCount() {
        var count = 0
        count = nextConsecutiveAutoPlayCount(count, isAutoPlay = true)
        count = nextConsecutiveAutoPlayCount(count, isAutoPlay = true)
        assertEquals(2, count)
        count = nextConsecutiveAutoPlayCount(count, isAutoPlay = false)
        assertEquals(0, count)
    }

    @Test
    fun promptDismissalRequiresAnExplicitPlayRequestAndActualPlayback() {
        assertFalse(
            shouldDismissStillWatchingPrompt(
                promptActive = true,
                playRequested = false,
                isActuallyPlaying = true,
            ),
        )
        assertFalse(
            shouldDismissStillWatchingPrompt(
                promptActive = true,
                playRequested = true,
                isActuallyPlaying = false,
            ),
        )
        assertFalse(
            shouldDismissStillWatchingPrompt(
                promptActive = false,
                playRequested = true,
                isActuallyPlaying = true,
            ),
        )
        assertTrue(
            shouldDismissStillWatchingPrompt(
                promptActive = true,
                playRequested = true,
                isActuallyPlaying = true,
            ),
        )
    }

    @Test
    fun episodeThresholdIsBoundedToTwoThroughSix() {
        assertEquals(2, normalizeStillWatchingEpisodeThreshold(0))
        assertEquals(6, normalizeStillWatchingEpisodeThreshold(99))
        assertEquals(4, normalizeStillWatchingEpisodeThreshold(4))
    }
}

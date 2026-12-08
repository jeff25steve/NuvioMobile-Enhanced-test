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
        val base = mapOf(
            "stillWatchingEnabled" to true,
            "autoPlayNextEpisodeEnabled" to true,
            "nextEpisodeHasAired" to true,
            "consecutiveAutoPlayCount" to 3,
            "threshold" to 3,
        )
        fun gate(
            still: Boolean = base.getValue("stillWatchingEnabled") as Boolean,
            autoplay: Boolean = base.getValue("autoPlayNextEpisodeEnabled") as Boolean,
            aired: Boolean = base.getValue("nextEpisodeHasAired") as Boolean,
            count: Int = base.getValue("consecutiveAutoPlayCount") as Int,
            threshold: Int = base.getValue("threshold") as Int,
        ) = shouldEnterStillWatchingPrompt(still, autoplay, aired, count, threshold)

        assertTrue(gate())
        assertFalse(gate(still = false))
        assertFalse(gate(autoplay = false))
        assertFalse(gate(aired = false))
        assertFalse(gate(count = 2))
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
        assertEquals(2, 0.coerceIn(MIN_STILL_WATCHING_EPISODE_THRESHOLD, MAX_STILL_WATCHING_EPISODE_THRESHOLD))
        assertEquals(6, 99.coerceIn(MIN_STILL_WATCHING_EPISODE_THRESHOLD, MAX_STILL_WATCHING_EPISODE_THRESHOLD))
    }
}

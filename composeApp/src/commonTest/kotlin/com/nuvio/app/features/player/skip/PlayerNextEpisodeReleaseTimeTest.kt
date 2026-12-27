package com.nuvio.app.features.player.skip

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerNextEpisodeReleaseTimeTest {
    @Test
    fun exactTimestampDoesNotOfferPrematureNextEpisodePlaybackOrDownload() {
        val utc = "2026-07-15T15:00:00Z"
        val exact = requireNotNull(parseEpisodeReleaseEpochMs(utc))
        assertFalse(PlayerNextEpisodeRules.hasEpisodeAired(utc, exact - 1))
        assertTrue(PlayerNextEpisodeRules.hasEpisodeAired(utc, exact))
    }

    @Test
    fun offsetTimestampUsesTheSameReleaseInstantAcrossMidnight() {
        val offset = "2026-07-16T01:00:00+02:00"
        val exact = requireNotNull(parseEpisodeReleaseEpochMs("2026-07-15T23:00:00Z"))
        assertFalse(PlayerNextEpisodeRules.hasEpisodeAired(offset, exact - 1))
        assertTrue(PlayerNextEpisodeRules.hasEpisodeAired(offset, exact))
    }

    @Test
    fun dateOnlyAndUnknownMatchTheSharedReleasePolicy() {
        val date = "2026-07-15"
        val midnight = requireNotNull(parseEpisodeReleaseEpochMs(date))
        assertFalse(PlayerNextEpisodeRules.hasEpisodeAired(date, midnight - 1))
        assertTrue(PlayerNextEpisodeRules.hasEpisodeAired(date, midnight))
        assertTrue(PlayerNextEpisodeRules.hasEpisodeAired(null, midnight))
        assertTrue(PlayerNextEpisodeRules.hasEpisodeAired("TBA", midnight))
    }
}

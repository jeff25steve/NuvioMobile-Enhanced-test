package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamSearchPlaybackPolicyTest {
    @Test
    fun skipsPluginWorkWheneverPlaybackIsActiveWithoutPlayerOptIn() {
        assertTrue(
            shouldSkipPluginScraperSearch(
                playbackActive = true,
                allowPluginScrapingDuringPlayback = false,
            ),
        )
    }

    @Test
    fun keepsPluginSearchesRequestedByTheActivePlayer() {
        assertFalse(
            shouldSkipPluginScraperSearch(
                playbackActive = true,
                allowPluginScrapingDuringPlayback = true,
            ),
        )
    }

    @Test
    fun keepsPluginSearchesWhenPlaybackIsInactive() {
        assertFalse(
            shouldSkipPluginScraperSearch(
                playbackActive = false,
                allowPluginScrapingDuringPlayback = false,
            ),
        )
    }

    @Test
    fun restartsAPlayerSearchWhenAnEarlierSessionAlreadySkippedPluginWork() {
        assertTrue(
            shouldRestartStreamSearchForPlayer(
                allowPluginScrapingDuringPlayback = true,
                pluginWorkSkipped = true,
            ),
        )
        assertFalse(
            shouldRestartStreamSearchForPlayer(
                allowPluginScrapingDuringPlayback = true,
                pluginWorkSkipped = false,
            ),
        )
        assertFalse(
            shouldRestartStreamSearchForPlayer(
                allowPluginScrapingDuringPlayback = false,
                pluginWorkSkipped = true,
            ),
        )
    }

    @Test
    fun doesNotCacheIncompleteResultsAfterPluginWorkWasSkipped() {
        assertFalse(shouldCacheStreamSearchResults(hasResults = true, pluginWorkSkipped = true))
        assertTrue(shouldCacheStreamSearchResults(hasResults = true, pluginWorkSkipped = false))
        assertFalse(shouldCacheStreamSearchResults(hasResults = false, pluginWorkSkipped = false))
    }
}

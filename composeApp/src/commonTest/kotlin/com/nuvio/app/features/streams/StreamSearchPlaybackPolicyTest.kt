package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamSearchPlaybackPolicyTest {
    @Test
    fun skipsPendingPluginWorkWhenPlaybackStartsAfterSearch() {
        assertTrue(shouldSkipPluginScraperSearch(searchStartedDuringPlayback = false, playbackActive = true))
    }

    @Test
    fun keepsPluginSearchWhenItWasStartedForAnActivePlayer() {
        assertFalse(shouldSkipPluginScraperSearch(searchStartedDuringPlayback = true, playbackActive = true))
    }

    @Test
    fun keepsPluginSearchWhenPlaybackHasNotStarted() {
        assertFalse(shouldSkipPluginScraperSearch(searchStartedDuringPlayback = false, playbackActive = false))
    }

    @Test
    fun doesNotSkipPluginSearchesRequestedByTheActivePlayer() {
        assertFalse(
            shouldSkipPluginScraperSearch(
                searchStartedDuringPlayback = false,
                playbackActive = true,
                allowPluginScrapingDuringPlayback = true,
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

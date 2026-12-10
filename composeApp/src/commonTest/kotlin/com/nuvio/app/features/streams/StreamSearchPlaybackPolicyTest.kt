package com.nuvio.app.features.streams

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import com.nuvio.app.features.plugins.PluginScraperLimiter
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun waitsForPlaybackToBecomeIdleBeforeRunningQueuedScrapers() = runTest {
        var playbackActive = true
        var waits = 0
        val firstIdleSignal = CompletableDeferred<Unit>()
        val secondIdleSignal = CompletableDeferred<Unit>()

        val task = async {
            awaitPluginScraperTurn(
                shouldPause = { playbackActive },
                awaitIdle = {
                    waits += 1
                    if (waits == 1) {
                        firstIdleSignal.await()
                        // Playback became active again before the scraper could start.
                        playbackActive = true
                    } else {
                        secondIdleSignal.await()
                        playbackActive = false
                    }
                },
            )
        }

        runCurrent()
        assertEquals(1, waits)
        assertFalse(task.isCompleted)

        firstIdleSignal.complete(Unit)
        runCurrent()
        assertEquals(2, waits)
        assertFalse(task.isCompleted)

        secondIdleSignal.complete(Unit)
        task.await()
        assertEquals(2, waits)
    }

    @Test
    fun waitingForPlaybackDoesNotReservePluginScraperPermit() = runTest {
        val limiter = PluginScraperLimiter(permits = 1)
        val playbackIdle = CompletableDeferred<Unit>()
        var playbackActive = true

        val backgroundSearch = async {
            runAfterPlaybackIdle(
                shouldPause = { playbackActive },
                awaitIdle = { playbackIdle.await() },
            ) {
                limiter.withSlot { "background" }
            }
        }

        runCurrent()
        assertFalse(backgroundSearch.isCompleted)

        // Another eligible scraper can use the only permit while this search waits for playback.
        assertEquals("player", limiter.withSlot { "player" })

        playbackActive = false
        playbackIdle.complete(Unit)
        assertEquals("background", backgroundSearch.await())
    }

    @Test
    fun doesNotCacheIncompleteResultsAfterPluginWorkWasSkipped() {
        assertFalse(shouldCacheStreamSearchResults(hasResults = true, pluginWorkSkipped = true))
        assertTrue(shouldCacheStreamSearchResults(hasResults = true, pluginWorkSkipped = false))
        assertFalse(shouldCacheStreamSearchResults(hasResults = false, pluginWorkSkipped = false))
    }
}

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
    fun skipsQueuedBackgroundScraperWhenPlaybackStartsWhileWaitingForPermit() = runTest {
        val limiter = PluginScraperLimiter(permits = 1)
        val permitHeld = CompletableDeferred<Unit>()
        val releasePermit = CompletableDeferred<Unit>()

        val existingScraper = async {
            limiter.withSlot {
                permitHeld.complete(Unit)
                releasePermit.await()
            }
        }
        runCurrent()
        assertTrue(permitHeld.isCompleted)

        var playbackActive = false
        var executionCount = 0
        val queuedBackgroundScraper = async {
            runPluginScraperIfAllowed(
                shouldSkip = {
                    shouldSkipPluginScraperSearch(
                        playbackActive = playbackActive,
                        allowPluginScrapingDuringPlayback = false,
                    )
                },
                onSkipped = { "skipped" },
                withSlot = { block -> limiter.withSlot { block() } },
                execute = {
                    executionCount += 1
                    "executed"
                },
            )
        }

        runCurrent()
        assertFalse(queuedBackgroundScraper.isCompleted)

        playbackActive = true
        releasePermit.complete(Unit)
        existingScraper.await()

        assertEquals("skipped", queuedBackgroundScraper.await())
        assertEquals(0, executionCount)
    }

    @Test
    fun playerRequestedScraperStillRunsDuringActivePlayback() = runTest {
        val limiter = PluginScraperLimiter(permits = 1)
        var executionCount = 0

        val result = runPluginScraperIfAllowed(
            shouldSkip = {
                shouldSkipPluginScraperSearch(
                    playbackActive = true,
                    allowPluginScrapingDuringPlayback = true,
                )
            },
            onSkipped = { "skipped" },
            withSlot = { block -> limiter.withSlot { block() } },
            execute = {
                executionCount += 1
                "executed"
            },
        )

        assertEquals("executed", result)
        assertEquals(1, executionCount)
    }

    @Test
    fun doesNotCacheIncompleteResultsAfterPluginWorkWasSkipped() {
        assertFalse(shouldCacheStreamSearchResults(hasResults = true, pluginWorkSkipped = true))
        assertTrue(shouldCacheStreamSearchResults(hasResults = true, pluginWorkSkipped = false))
        assertFalse(shouldCacheStreamSearchResults(hasResults = false, pluginWorkSkipped = false))
    }
    @Test
    fun resumesWaitWhenPlayerRequestJoinsBeforePlaybackEnds() = runTest {
        val playbackIdle = CompletableDeferred<Unit>()
        val playerPriority = CompletableDeferred<Unit>()
        var shouldPause = true

        val wait = async {
            awaitPluginScraperTurn(
                shouldPause = { shouldPause },
                awaitIdle = { playbackIdle.await() },
                awaitPriority = { playerPriority.await() },
            )
        }

        runCurrent()
        assertFalse(wait.isCompleted)

        shouldPause = false
        playerPriority.complete(Unit)
        wait.await()

        assertFalse(playbackIdle.isCompleted)
    }

}

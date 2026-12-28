package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerSeekTrackingOwnershipTest {
    @Test
    fun slowStopCannotRestartOldEpisodeOrSetPendingForNewEpisode() = runTest {
        val stopStarted = CompletableDeferred<Unit>()
        val stopFinished = CompletableDeferred<Unit>()
        var current = true
        val restarts = mutableListOf<String>()
        val pending = mutableListOf<Boolean>()
        val work = launch {
            runSeekScrobbleStopAndRestart(
                isCurrentPlayback = { current },
                isShortDuration = { false },
                shouldRestart = { true },
                isPlaying = { true },
                stop = { stopStarted.complete(Unit); stopFinished.await() },
                restart = { restarts += "old-media" },
                setPendingRestart = { pending += it },
            )
        }
        stopStarted.await()
        current = false
        stopFinished.complete(Unit)
        work.join()
        assertTrue(restarts.isEmpty())
        assertTrue(pending.isEmpty())
    }

    @Test
    fun revokedPlaybackWhilePausedCannotArmNewEpisodesRestart() = runTest {
        val stopStarted = CompletableDeferred<Unit>()
        val stopFinished = CompletableDeferred<Unit>()
        var current = true
        val pending = mutableListOf<Boolean>()
        val work = launch {
            runSeekScrobbleStopAndRestart(
                isCurrentPlayback = { current },
                isShortDuration = { false },
                shouldRestart = { true },
                isPlaying = { false },
                stop = { stopStarted.complete(Unit); stopFinished.await() },
                restart = { error("must not restart") },
                setPendingRestart = { pending += it },
            )
        }
        stopStarted.await()
        current = false
        stopFinished.complete(Unit)
        work.join()
        assertTrue(pending.isEmpty())
    }

    @Test
    fun currentPlaybackKeepsExistingPlayingAndPausedRestartBehavior() = runTest {
        for (playing in listOf(true, false)) {
            val calls = mutableListOf<String>()
            runSeekScrobbleStopAndRestart(
                isCurrentPlayback = { true },
                isShortDuration = { false },
                shouldRestart = { true },
                isPlaying = { playing },
                stop = { calls += "stop" },
                restart = { calls += "start" },
                setPendingRestart = { calls += "pending:$it" },
            )
            assertEquals(
                if (playing) listOf("stop", "pending:false", "start") else listOf("stop", "pending:true"),
                calls,
            )
        }
    }

    @Test
    fun seekOwnershipRejectsSharedVideoEpisodeAndControllerAba() {
        val key = PlaybackKey("shared-source", "shared-video", 1, 2)
        val controller = Any()
        val owner = SeekPlaybackOwnership(key, 7, "show-a", "series", controller)
        assertTrue(owner.matches(SeekPlaybackOwnership(key.copy(), 7, "show-a", "series", controller)))
        assertFalse(owner.matches(SeekPlaybackOwnership(key.copy(episodeNumber = 3), 7, "show-a", "series", controller)))
        assertFalse(owner.matches(SeekPlaybackOwnership(key, 7, "show-a", "series", Any())))
        assertFalse(owner.matches(SeekPlaybackOwnership(key, 9, "show-a", "series", controller)))
        assertFalse(owner.matches(SeekPlaybackOwnership(key, 7, "show-b", "series", controller)))
    }

    @Test
    fun queuedSeekRestartCannotDispatchAfterPlaybackOrAccountChanges() = runTest {
        var current = true
        var starts = 0
        val work = launch {
            runSeekScrobbleStartIfCurrent(
                isCurrentPlayback = { current },
                isShortDuration = { false },
                start = { starts++ },
            )
        }
        // The START was queued but its owner changes before the coroutine executes.
        current = false
        runCurrent()
        work.join()
        assertEquals(0, starts)
    }

    @Test
    fun currentQueuedSeekRestartStillDispatches() = runTest {
        var starts = 0
        runSeekScrobbleStartIfCurrent(
            isCurrentPlayback = { true },
            isShortDuration = { false },
            start = { starts++ },
        )
        assertEquals(1, starts)
    }

    @Test
    fun obsoletePlaybackIsRejectedBeforeStopDispatch() = runTest {
        var stops = 0
        runSeekScrobbleStopAndRestart(
            isCurrentPlayback = { false },
            isShortDuration = { false },
            shouldRestart = { true },
            isPlaying = { true },
            stop = { stops++ },
            restart = {},
            setPendingRestart = {},
        )
        assertEquals(0, stops)
    }
}

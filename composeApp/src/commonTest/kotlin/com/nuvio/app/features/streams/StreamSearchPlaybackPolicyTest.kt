package com.nuvio.app.features.streams

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamSearchPlaybackPolicyTest {
    @Test
    fun promotesQueuedBackgroundScraperWhenPlayerRequestJoinsDuringPlayback() = runTest {
        var playbackActive = true
        var playerRequestJoined = false
        var idleWaitCount = 0

        awaitPluginScraperTurn(
            shouldPause = { playbackActive && !playerRequestJoined },
            awaitIdle = {
                idleWaitCount += 1
                playerRequestJoined = true
            },
        )

        assertEquals(1, idleWaitCount)
        assertTrue(playbackActive)
    }
}

package com.nuvio.app.core.memory

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackActivityTest {
    @Test
    fun awaitIdleWaitsUntilEveryPlayerHasExited() = runTest {
        PlaybackActivity.enter()
        PlaybackActivity.enter()
        try {
            var resumed = false
            val waiter = launch {
                PlaybackActivity.awaitIdle()
                resumed = true
            }

            runCurrent()
            assertFalse(resumed)

            PlaybackActivity.exit()
            runCurrent()
            assertFalse(resumed)

            PlaybackActivity.exit()
            waiter.join()
            assertTrue(resumed)
        } finally {
            // Keep the process-wide counter balanced even if an assertion fails.
            PlaybackActivity.exit()
            PlaybackActivity.exit()
        }
    }

    @Test
    fun exitNeverMakesTheActivePlayerCountNegative() = runTest {
        PlaybackActivity.exit()
        assertFalse(PlaybackActivity.isActive)
        PlaybackActivity.enter()
        assertTrue(PlaybackActivity.isActive)
        PlaybackActivity.exit()
        assertFalse(PlaybackActivity.isActive)
    }
}

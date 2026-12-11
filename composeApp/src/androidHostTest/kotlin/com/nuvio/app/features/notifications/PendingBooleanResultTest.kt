package com.nuvio.app.features.notifications

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PendingBooleanResultTest {
    @Test
    fun completingPendingRequestResumesExactlyOnce() = runBlocking {
        val pending = PendingBooleanResult()
        val result = async { pending.await() }
        yield()

        pending.complete(true)

        assertTrue(result.await())
        assertFalse(pending.hasPendingResult())
    }

    @Test
    fun cancellingWaitingActivityRequestClearsContinuation() = runBlocking {
        val pending = PendingBooleanResult()
        val waiting = launch { pending.await() }
        yield()

        waiting.cancelAndJoin()

        assertFalse(pending.hasPendingResult())
        // A late Android permission callback after Activity teardown is harmless.
        pending.complete(true)
        assertFalse(pending.hasPendingResult())
    }

    @Test
    fun explicitTeardownCancelsWaitingRequest() = runBlocking {
        val pending = PendingBooleanResult()
        val waiting = async { runCatching { pending.await() }.isFailure }
        yield()

        pending.cancel()

        assertTrue(waiting.await())
        assertFalse(pending.hasPendingResult())
    }
}

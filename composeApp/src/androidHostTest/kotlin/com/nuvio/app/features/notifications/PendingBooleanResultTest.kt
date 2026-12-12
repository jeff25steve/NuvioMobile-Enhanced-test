package com.nuvio.app.features.notifications

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun concurrentCallersShareOnePermissionResult() = runBlocking {
        val pending = PendingBooleanResult()
        var promptRegistrations = 0
        val first = async { pending.await { promptRegistrations++ } }
        yield()
        val second = async { pending.await() }
        yield()

        assertEquals(1, promptRegistrations)
        assertTrue(pending.hasPendingResult())

        pending.complete(true)

        assertTrue(first.await())
        assertTrue(second.await())
        assertFalse(pending.hasPendingResult())
    }

    @Test
    fun registrationFailureClearsPendingResultAndAllowsRetry() = runBlocking {
        val pending = PendingBooleanResult()
        val failure = runCatching {
            pending.await { throw IllegalStateException("permission request could not be registered") }
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertFalse(pending.hasPendingResult())

        var registrations = 0
        val retry = async { pending.await { registrations++ } }
        yield()

        assertEquals(1, registrations)
        pending.complete(true)
        assertTrue(retry.await())
    }

    @Test
    fun cancellingOneWaiterDoesNotCancelOtherWaiters() = runBlocking {
        val pending = PendingBooleanResult()
        val cancelled = async { pending.await() }
        val remaining = async { pending.await() }
        yield()

        cancelled.cancelAndJoin()
        assertTrue(pending.hasPendingResult())

        pending.complete(true)

        assertTrue(remaining.await())
        assertFalse(pending.hasPendingResult())
    }

    @Test
    fun activityTeardownClearsSharedResultAfterCallerCancellation() = runBlocking {
        val pending = PendingBooleanResult()
        val waiting = launch { pending.await() }
        yield()

        waiting.cancelAndJoin()

        // The system permission dialog may still be open after its caller is cancelled.
        assertTrue(pending.hasPendingResult())

        // Activity teardown invalidates the outstanding callback session.
        pending.cancel()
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
    @Test
    fun lateCallbackFromOldActivityCannotCompleteNewActivityRequest() {
        val oldActivity = Any()
        val newActivity = Any()

        assertFalse(isCurrentPermissionRequest(newActivity, oldActivity))
        assertTrue(isCurrentPermissionRequest(newActivity, newActivity))
        assertFalse(isCurrentPermissionRequest(null, oldActivity))
    }

}
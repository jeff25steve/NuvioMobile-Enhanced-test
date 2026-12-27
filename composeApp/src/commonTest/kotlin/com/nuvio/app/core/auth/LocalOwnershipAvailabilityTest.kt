package com.nuvio.app.core.auth

import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalOwnershipAvailabilityTest {
    @Test
    fun readyProfileFinishNotifiesWaitingHydrationWithoutRevivingOldOwner() = runTest {
        val profiles = ProfileSettingsOwnership(1)
        val old = profiles.beginSelection(1) {}
        assertTrue(profiles.finishSelection(old))
        val next = profiles.beginSelection(1) {}
        val prior = profiles.availability.value
        assertNull(profiles.capture(1))
        val ready = async(start = CoroutineStart.UNDISPATCHED) {
            profiles.availability.first { it > prior }
        }
        assertFalse(ready.isCompleted)
        assertFalse(profiles.finishSelection(old))
        assertTrue(profiles.finishSelection(next))
        assertEquals(prior + 1, withTimeout(1_000) { ready.await() })
        assertEquals(next, profiles.capture(1))
        assertNull(profiles.runIfCurrent(old) { true })
        // Repeated finish of the same already-ready selection is not a transition.
        assertTrue(profiles.finishSelection(next))
        assertEquals(prior + 1, profiles.availability.value)
    }

    @Test
    fun cancelledProfileSelectionDoesNotAnnounceReadiness() = runTest {
        val profiles = ProfileSettingsOwnership(1)
        val owner = profiles.beginSelection(1) {}
        profiles.cancelSelection(owner)
        assertFalse(profiles.finishSelection(owner))
        assertEquals(0L, profiles.availability.value)
        assertNull(profiles.capture(1))
        val next = profiles.beginSelection(1) {}
        assertTrue(profiles.finishSelection(next))
        assertEquals(1L, profiles.availability.value)
    }

    @Test
    fun finalImportFinishReopensCachedAdmissionAndNotifiesWithoutRevivingOldLease() = runTest {
        val gate = AuthSessionOperationGate()
        val old = assertNotNull(gate.captureIdleLocalStamp { it })
        val one = assertNotNull(gate.beginOperation(Job()))
        val two = assertNotNull(gate.beginOperation(Job()))
        val prior = gate.availability.value
        val available = async(start = CoroutineStart.UNDISPATCHED) {
            gate.availability.first { it > prior }
        }
        assertNull(gate.captureIdleLocalStamp { it })
        gate.finishOperation(one)
        assertFalse(available.isCompleted)
        gate.finishOperation(two)
        assertEquals(prior + 1, withTimeout(1_000) { available.await() })
        assertNotNull(gate.captureIdleLocalStamp { it })
        assertFalse(gate.runIfIdleLocalStampCurrent(old) {})
        gate.finishOperation(two)
        assertEquals(prior + 1, gate.availability.value)
    }

    @Test
    fun cancelledImportCompletionAnnouncesIdleAfterFinallyRuns() = runTest {
        val gate = AuthSessionOperationGate()
        val registered = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        val job = launch {
            val operation = assertNotNull(gate.beginOperation(coroutineContext[Job]!!))
            try {
                registered.complete(Unit)
                hold.await()
            } finally {
                gate.finishOperation(operation)
            }
        }
        registered.await()
        val prior = gate.availability.value
        assertNull(gate.captureIdleLocalStamp { it })
        job.cancelAndJoin()
        assertEquals(prior + 1, gate.availability.value)
        assertNotNull(gate.captureIdleLocalStamp { it })
    }

    @Test
    fun resetHandoffAndAbortedWaiterOnlyAnnounceActualReopen() = runTest {
        val gate = AuthSessionOperationGate()
        val old = assertNotNull(gate.captureIdleLocalStamp { it })
        gate.beginReset()
        val queued = launch(start = CoroutineStart.UNDISPATCHED) { gate.beginReset(); gate.endReset() }
        val prior = gate.availability.value
        queued.cancelAndJoin()
        assertEquals(prior, gate.availability.value)
        assertFalse(gate.runIfOpen {})
        gate.endReset()
        assertEquals(prior + 1, gate.availability.value)
        assertTrue(gate.runIfOpen {})
        assertFalse(gate.runIfIdleLocalStampCurrent(old) {})
    }

    @Test
    fun cancellingLastReservedResetAfterHandoffAnnouncesReopen() = runTest {
        val gate = AuthSessionOperationGate()
        gate.beginReset()
        val queued = launch(start = CoroutineStart.UNDISPATCHED) { gate.beginReset(); gate.endReset() }
        gate.endReset()
        assertFalse(gate.runIfOpen {})
        assertEquals(0L, gate.availability.value)
        queued.cancelAndJoin()
        assertTrue(gate.runIfOpen {})
        assertEquals(1L, gate.availability.value)
    }

    @Test
    fun reopeningLiveGateWithInFlightImportAndThenIdleBothNotify() = runTest {
        val gate = AuthSessionOperationGate()
        val operation = assertNotNull(gate.beginOperation(Job()))
        gate.beginReset()
        gate.endReset()
        assertEquals(1L, gate.availability.value)
        assertTrue(gate.runIfOpen {})
        assertNull(gate.captureIdleLocalStamp { it })
        gate.finishOperation(operation)
        assertEquals(2L, gate.availability.value)
        assertNotNull(gate.captureIdleLocalStamp { it })
    }

    @Test
    fun concurrentFinishPublishesOnlyActualTransitionsAndNeverRegressesRevision() = runTest {
        val gate = AuthSessionOperationGate()
        val profiles = ProfileSettingsOwnership(1)
        repeat(30) { round ->
            val owner = profiles.beginSelection(1) {}
            val operations = List(12) { assertNotNull(gate.beginOperation(Job())) }
            coroutineScope {
                operations.map { operation ->
                    async(Dispatchers.Default) { gate.finishOperation(operation); profiles.finishSelection(owner) }
                }.awaitAll()
            }
            assertEquals(round + 1L, gate.availability.value)
            assertEquals(round + 1L, profiles.availability.value)
        }
    }
}

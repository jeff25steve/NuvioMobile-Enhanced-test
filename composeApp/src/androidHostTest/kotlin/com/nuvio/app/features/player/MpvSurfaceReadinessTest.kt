package com.nuvio.app.features.player

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MpvSurfaceReadinessTest {
    @Test
    fun observerRegistryRemovesRegistrationsAfterReleaseHasStarted() {
        val registry = MpvObserverRegistry<String, String>()
        val eventObserver = "event"
        val logObserver = "log"

        registry.addEvent(eventObserver)
        registry.addLog(logObserver)
        registry.beginRelease()

        assertFalse(registry.addEvent("late-event"))
        assertFalse(registry.addLog("late-log"))
        assertFalse(registry.removeEvent(eventObserver))
        assertFalse(registry.removeLog(logObserver))
        assertEquals(listOf(eventObserver), registry.drainEventObservers())
        assertEquals(listOf(logObserver), registry.drainLogObservers())
        assertTrue(registry.drainEventObservers().isEmpty())
        assertTrue(registry.drainLogObservers().isEmpty())
    }

    @Test
    fun duplicateObserverRegistrationRemainsTrackedUntilRelease() {
        val registry = MpvObserverRegistry<String, String>()
        val eventObserver = "event"
        val logObserver = "log"

        assertTrue(registry.addEvent(eventObserver))
        assertFalse(registry.addEvent(eventObserver))
        assertTrue(registry.addLog(logObserver))
        assertFalse(registry.addLog(logObserver))

        registry.beginRelease()

        assertEquals(listOf(eventObserver), registry.drainEventObservers())
        assertEquals(listOf(logObserver), registry.drainLogObservers())
    }

    @Test
    fun observerRegistryDoesNotRetainObserversRemovedBeforeRelease() {
        val registry = MpvObserverRegistry<String, String>()
        val eventObserver = "event"
        val logObserver = "log"

        registry.addEvent(eventObserver)
        registry.addLog(logObserver)
        assertTrue(registry.removeEvent(eventObserver))
        assertTrue(registry.removeLog(logObserver))
        registry.beginRelease()

        assertTrue(registry.drainEventObservers().isEmpty())
        assertTrue(registry.drainLogObservers().isEmpty())
    }

    @Test
    fun invalidatedSurfaceGenerationCannotAttachAfterRecreation() {
        val generations = MpvSurfaceGeneration()
        val first = generations.begin()!!

        assertTrue(generations.invalidate(first))
        val second = generations.begin()!!

        assertTrue(!generations.isCurrent(first))
        assertTrue(generations.isCurrent(second))
    }

    @Test
    fun staleDestroyCannotInvalidateNewerSurfaceGeneration() {
        val generations = MpvSurfaceGeneration()
        val first = generations.begin()!!
        val second = generations.begin()!!

        assertTrue(!generations.invalidate(first))
        assertTrue(generations.isCurrent(second))
    }

    @Test
    fun releasingSurfaceGenerationsRejectsFutureAttachAndResizeWork() {
        val generations = MpvSurfaceGeneration()
        val active = generations.begin()!!

        generations.release()

        assertTrue(!generations.isCurrent(active))
        assertEquals(null, generations.begin())
        assertTrue(!generations.invalidate(active))
    }

    @Test
    fun videoOutputReleaseGateIgnoresReconfigWhileAndroidVoIsStillActive() {
        val gate = MpvVideoOutputReleaseGate()

        gate.onVideoReconfigured("gpu")

        assertTrue(!gate.isComplete())
    }

    @Test
    fun videoOutputReleaseGateCompletesOnlyAfterVoIsUnavailableOrNull() {
        val gate = MpvVideoOutputReleaseGate()

        gate.onVideoReconfigured("gpu")
        assertTrue(!gate.isComplete())

        gate.onVideoReconfigured(null)

        assertTrue(gate.isComplete())
    }

    @Test
    fun videoOutputReleaseGateAcceptsNullVoAsDetached() {
        val gate = MpvVideoOutputReleaseGate()

        gate.onVideoReconfigured("null")

        assertTrue(gate.isComplete())
    }

    @Test
    fun videoOutputReleaseGatePropagatesObserverReadFailure() = runTest {
        val gate = MpvVideoOutputReleaseGate()

        gate.fail(IllegalStateException("current-vo query failed"))

        assertFailsWith<IllegalStateException> {
            gate.await()
        }
    }

    @Test
    fun successfulSurfaceAttachmentReleasesWaitingPlayback() = runTest {
        val readiness = MpvSurfaceReadiness()
        val waitingPlayback = async { readiness.await() }
        runCurrent()

        readiness.complete()

        waitingPlayback.await()
    }

    @Test
    fun failedSurfaceAttachmentPropagatesFailureMessage() = runTest {
        val readiness = MpvSurfaceReadiness()
        val waitingPlayback = async { runCatching { readiness.await() } }
        runCurrent()
        val failure = IllegalStateException("surface attachment failed")

        readiness.fail(failure)

        val observed = waitingPlayback.await().exceptionOrNull()
        assertEquals(failure.message, observed?.message)
    }

    @Test
    fun releasingPlayerCancelsWaitingPlayback() = runTest {
        val readiness = MpvSurfaceReadiness()
        val waitingPlayback = async { readiness.await() }
        runCurrent()

        readiness.cancel()
        runCurrent()

        assertTrue(waitingPlayback.isCancelled)
    }
}

package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MpvPositionSnapshotPumpTest {
    @Test
    fun blockedNativeReadConflatesTenThousandEventsIntoOneTrailingRead() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var current = 0
        var reads = 0
        val published = mutableListOf<Int>()
        val pump = MpvPositionSnapshotPump(this, dispatcher) {
            val sampled = current
            if (reads++ == 0) release.await()
            published += sampled
        }
        try {
            pump.request()
            runCurrent()
            assertEquals(1, reads)
            repeat(10_000) {
                current++
                pump.request()
            }
            runCurrent()
            assertEquals(1, reads)
            release.complete(Unit)
            runCurrent()
            assertEquals(2, reads)
            assertEquals(listOf(0, 10_000), published)
        } finally {
            pump.close()
        }
    }

    @Test
    fun uncontendedPositionEventsEachReadAndPublishImmediately() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var current = 0
        val published = mutableListOf<Int>()
        val pump = MpvPositionSnapshotPump(this, dispatcher) { published += current }
        try {
            repeat(4) {
                current++
                pump.request()
                runCurrent()
            }
            assertEquals(listOf(1, 2, 3, 4), published)
        } finally {
            pump.close()
        }
    }

    @Test
    fun closingCancelsTheBlockedReadAndDiscardsPendingAndLateSignals() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var reads = 0
        var published = 0
        val pump = MpvPositionSnapshotPump(this, dispatcher) {
            reads++
            release.await()
            published++
        }
        pump.request()
        runCurrent()
        pump.request()
        pump.close()
        release.complete(Unit)
        pump.request()
        runCurrent()
        assertEquals(1, reads)
        assertEquals(0, published)
    }

    @Test
    fun recentPositionPublicationDefersFallbackUntilExactCompletionAge() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val starts = mutableListOf<Long>()
        val pump = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) {
            starts += testScheduler.currentTime
            delay(20L)
        }
        val fallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        try {
            runCurrent()
            assertEquals(listOf(0L), starts)
            advanceTimeBy(200L)
            pump.request()
            runCurrent()
            assertEquals(listOf(0L, 200L), starts)
            advanceTimeBy(269L)
            runCurrent()
            assertEquals(listOf(0L, 200L), starts)
            advanceTimeBy(1L)
            runCurrent()
            assertEquals(listOf(0L, 200L, 470L), starts)
        } finally {
            fallback.cancel()
            pump.close()
        }
    }

    @Test
    fun fallbackPreservesExactCadenceWithoutPositionEvents() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val starts = mutableListOf<Long>()
        val pump = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) {
            starts += testScheduler.currentTime
            delay(20L)
        }
        val fallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        try {
            runCurrent()
            advanceTimeBy(539L)
            runCurrent()
            assertEquals(listOf(0L, 270L), starts)
            advanceTimeBy(1L)
            runCurrent()
            assertEquals(listOf(0L, 270L, 540L), starts)
        } finally {
            fallback.cancel()
            pump.close()
        }
    }

    @Test
    fun fallbackJoinsBlockedPositionReadWithoutAddingPendingDemand() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var starts = 0
        val pump = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) {
            if (starts++ == 0) release.await()
        }
        pump.request()
        runCurrent()
        assertEquals(1, starts)
        val fallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        try {
            runCurrent()
            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(1, starts)
            release.complete(Unit)
            runCurrent()
            assertEquals(1, starts)
            advanceTimeBy(249L)
            runCurrent()
            assertEquals(1, starts)
            advanceTimeBy(1L)
            runCurrent()
            assertEquals(2, starts)
        } finally {
            fallback.cancel()
            pump.close()
        }
    }

    @Test
    fun closedPumpWakesFallbackAwaitingPublicationAndDiscardsLateSignals() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var starts = 0
        var completed = 0
        val pump = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) {
            starts++
            release.await()
            completed++
        }
        val fallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        runCurrent()
        assertEquals(1, starts)
        pump.close()
        release.complete(Unit)
        pump.request()
        runCurrent()
        assertTrue(fallback.isCompleted)
        assertEquals(1, starts)
        assertEquals(0, completed)
    }

    @Test
    fun fallbackWaitingOnFreshnessNeverRequestsAfterOwnerCloses() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var reads = 0
        val pump = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) { reads++ }
        pump.request()
        runCurrent()
        val fallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        runCurrent()
        assertEquals(1, reads)
        pump.close()
        advanceTimeBy(250L)
        runCurrent()
        assertTrue(fallback.isCompleted)
        assertEquals(1, reads)
    }

    @Test
    fun cancelledWorkerScopeWakesFallbackAndDoesNotAffectReplacementOwner() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val workerScope = CoroutineScope(SupervisorJob() + dispatcher)
        val release = CompletableDeferred<Unit>()
        var oldReads = 0
        val old = MpvPositionSnapshotPump(workerScope, dispatcher, { testScheduler.currentTime }) {
            oldReads++
            release.await()
        }
        val fallback = launch(dispatcher) { old.runPeriodicFallback(250L) }
        runCurrent()
        assertEquals(1, oldReads)
        workerScope.cancel()
        release.complete(Unit)
        old.request()
        runCurrent()
        assertTrue(fallback.isCompleted)
        assertEquals(1, oldReads)

        var newReads = 0
        val replacement = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) {
            newReads++
        }
        val replacementFallback = launch(dispatcher) { replacement.runPeriodicFallback(250L) }
        try {
            runCurrent()
            assertEquals(1, newReads)
            assertEquals(1, oldReads)
        } finally {
            replacementFallback.cancel()
            replacement.close()
        }
    }

    @Test
    fun explicitCloseWakesFallbackEvenIfNativeReadHasNotReturned() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val release = CompletableDeferred<Unit>()
        var starts = 0
        val pump = MpvPositionSnapshotPump(this, dispatcher, { testScheduler.currentTime }) {
            starts++
            withContext(NonCancellable) { release.await() }
        }
        val fallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        try {
            runCurrent()
            assertEquals(1, starts)
            pump.close()
            runCurrent()
            assertTrue(fallback.isCompleted)
            pump.request()
            runCurrent()
            assertEquals(1, starts)
        } finally {
            release.complete(Unit)
            fallback.cancel()
            pump.close()
        }
        runCurrent()
        // The returning cancelled callback must not restore a fresh publication state.
        val lateFallback = launch(dispatcher) { pump.runPeriodicFallback(250L) }
        runCurrent()
        assertTrue(lateFallback.isCompleted)
        assertEquals(1, starts)
    }
}

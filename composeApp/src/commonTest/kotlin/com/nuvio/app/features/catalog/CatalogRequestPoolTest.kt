package com.nuvio.app.features.catalog

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRequestPoolTest {
    @Test
    fun concurrentConsumersShareOneFetchAndCancellingOneDoesNotCancelTheOther() = runTest {
        val gate = CompletableDeferred<String>()
        var starts = 0
        var finished = 0
        val pool = CatalogRequestPool(backgroundScope) { _, _ ->
            starts++
            try {
                gate.await()
            } finally {
                finished++
            }
        }
        val first = async { pool.await("catalog", false) }
        val second = async { pool.await("catalog", false) }
        runCurrent()
        assertEquals(1, starts)

        first.cancelAndJoin()
        runCurrent()
        assertEquals(0, finished)
        assertFalse(second.isCompleted)

        gate.complete("response")
        assertEquals("response", second.await())
        assertEquals(1, finished)
        assertEquals(1, starts)
    }

    @Test
    fun abandonedRequestsReleaseAllEightHostSlotsForTheCurrentCatalog() = runTest {
        // Match the Android add-on client's per-host admission limit without
        // making external requests or depending on real wall-clock scheduling.
        val hostSlots = Semaphore(8)
        var staleStarted = 0
        var staleFinished = 0
        val pool = CatalogRequestPool(backgroundScope) { url, _ ->
            hostSlots.withPermit {
                if (url == "current") {
                    "current response"
                } else {
                    staleStarted++
                    try {
                        awaitCancellation()
                    } finally {
                        staleFinished++
                    }
                }
            }
        }
        val abandoned = List(8) { i -> launch { pool.await("stale-$i", false) } }
        runCurrent()
        assertEquals(8, staleStarted)

        val current = async { pool.await("current", false) }
        runCurrent()
        assertFalse(current.isCompleted)
        abandoned.forEach { it.cancel() }
        abandoned.joinAll()
        runCurrent()
        assertEquals(8, staleFinished)
        assertTrue(current.isCompleted)
        assertEquals("current response", current.await())
    }

    @Test
    fun abandonedOldGenerationCannotRemoveOrCancelNewSameKeyConsumers() = runTest {
        var starts = 0
        val oldCleanup = CompletableDeferred<Unit>()
        val freshResult = CompletableDeferred<String>()
        val pool = CatalogRequestPool(backgroundScope) { _, _ ->
            if (++starts == 1) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { oldCleanup.await() }
                }
            } else {
                freshResult.await()
            }
        }
        try {
            val obsolete = async { pool.await("catalog", false) }
            runCurrent()
            obsolete.cancelAndJoin()
            runCurrent()

            val current = async { pool.await("catalog", false) }
            runCurrent()
            assertEquals(2, starts)
            oldCleanup.complete(Unit)
            runCurrent()
            val second = async { pool.await("catalog", false) }
            runCurrent()
            assertEquals(2, starts)
            freshResult.complete("fresh response")
            runCurrent()
            assertEquals("fresh response", current.await())
            assertEquals("fresh response", second.await())
        } finally {
            // Even a failed assertion must not strand non-cancellable cleanup.
            oldCleanup.complete(Unit)
            freshResult.complete("fresh response")
        }
    }

    @Test
    fun cancellingProducerIsNotJoinedWhilstItsOwnCleanupIsPending() = runTest {
        val cleanup = CompletableDeferred<Unit>()
        var starts = 0
        val pool = CatalogRequestPool(backgroundScope) { _, _ ->
            if (++starts == 1) {
                try {
                    currentCoroutineContext().cancel()
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { cleanup.await() }
                }
            } else {
                "fresh response"
            }
        }
        try {
            val old = async { runCatching { pool.await("catalog", false) } }
            runCurrent()
            assertEquals(1, starts)
            val fresh = async { pool.await("catalog", false) }
            runCurrent()
            assertEquals(2, starts)
            assertEquals("fresh response", fresh.await())
            cleanup.complete(Unit)
            assertTrue(old.await().isFailure)
        } finally {
            cleanup.complete(Unit)
        }
    }

    @Test
    fun failedAndCompletedRequestsAreNotReusedAndForceRefreshHasItsOwnKey() = runTest {
        // Production uses SupervisorJob, so a failed producer does not cancel
        // unrelated producers in the shared request scope.
        val scope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext[Job]))
        val calls = mutableListOf<Boolean>()
        val cachedResult = CompletableDeferred<String>()
        val forcedResult = CompletableDeferred<String>()
        val pool = CatalogRequestPool(scope) { _, forceRefresh ->
            calls += forceRefresh
            if (calls.size == 1) error("synthetic transport failure")
            if (forceRefresh) forcedResult.await() else cachedResult.await()
        }
        val failed = async { runCatching { pool.await("catalog", false) } }
        runCurrent()
        assertTrue(failed.await().isFailure)

        val normal = async { pool.await("catalog", false) }
        val forced = async { pool.await("catalog", true) }
        runCurrent()
        assertEquals(listOf(false, false, true), calls)
        cachedResult.complete("normal")
        forcedResult.complete("forced")
        assertEquals("normal", normal.await())
        assertEquals("forced", forced.await())

        val subsequent = async { pool.await("catalog", false) }
        runCurrent()
        assertEquals("normal", subsequent.await())
        assertEquals(listOf(false, false, true, false), calls)
    }
}

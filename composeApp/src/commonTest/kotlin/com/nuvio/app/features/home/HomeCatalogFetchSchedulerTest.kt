package com.nuvio.app.features.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HomeCatalogFetchSchedulerTest {
    @Test
    fun queuedCatalogsOnlyStartWhenEarlierWorkersBecomeAvailable() = runTest {
        val started = mutableListOf<Int>()
        val completed = mutableListOf<Int>()
        val releaseFirstWave = CompletableDeferred<Unit>()

        val collector = backgroundScope.launch {
            homeCatalogFetchResults(
                requests = (1..5).toList(),
                maxConcurrent = 2,
            ) { request ->
                started += request
                if (request <= 2) releaseFirstWave.await()
                request
            }.collect { (request, result) ->
                assertTrue(result.isSuccess)
                completed += request
            }
        }

        runCurrent()

        assertEquals(listOf(1, 2), started)

        releaseFirstWave.complete(Unit)
        runCurrent()

        assertEquals(listOf(1, 2, 3, 4, 5), started)
        assertEquals((1..5).toList(), completed.sorted())
        collector.cancel()
    }

    @Test
    fun oneFailedCatalogDoesNotPreventLaterCatalogsFromCompleting() = runTest {
        val results = mutableListOf<Pair<String, Result<String>>>()

        homeCatalogFetchResults(
            requests = listOf("broken", "healthy"),
            maxConcurrent = 1,
        ) { request ->
            if (request == "broken") error("provider unavailable")
            "loaded"
        }.collect { results += it }

        assertEquals("broken", results[0].first)
        assertTrue(results[0].second.isFailure)
        assertEquals("healthy", results[1].first)
        assertEquals("loaded", results[1].second.getOrNull())
    }

    @Test
    fun requestLocalTimeoutsDoNotStrandQueuedCatalogs() = runTest {
        val results = linkedMapOf<Int, Result<Int>>()
        withTimeout(1_000) {
            homeCatalogFetchResults(requests = (1..5).toList(), maxConcurrent = 2) { request ->
                if (request <= 2) withTimeout(10) { awaitCancellation() }
                request
            }.collect { (request, result) ->
                results[request] = result
            }
        }

        assertEquals((1..5).toSet(), results.keys)
        assertTrue(results.getValue(1).isFailure)
        assertTrue(results.getValue(2).isFailure)
        assertEquals(listOf(3, 4, 5), (3..5).map { results.getValue(it).getOrThrow() })
    }

    @Test
    fun requestCancellingItsOwnScopeDoesNotRemoveTheWorker() = runTest {
        val results = linkedMapOf<Int, Result<Int>>()
        withTimeout(1_000) {
            homeCatalogFetchResults(requests = (1..3).toList(), maxConcurrent = 1) { request ->
                if (request == 1) {
                    currentCoroutineContext().cancel()
                    awaitCancellation()
                }
                request
            }.collect { (request, result) ->
                results[request] = result
            }
        }
        assertTrue(results.getValue(1).isFailure)
        assertEquals(2, results.getValue(2).getOrThrow())
        assertEquals(3, results.getValue(3).getOrThrow())
    }

    @Test
    fun cancellingCollectionCancelsWorkersWithoutStartingQueuedRequests() = runTest {
        val started = mutableListOf<Int>()
        val cleanedUp = mutableListOf<Int>()
        val collector = backgroundScope.launch {
            homeCatalogFetchResults(requests = (1..5).toList(), maxConcurrent = 2) { request ->
                started += request
                try {
                    awaitCancellation()
                } finally {
                    cleanedUp += request
                }
            }.collect { error("Cancelled request must not publish a result") }
        }
        runCurrent()
        collector.cancelAndJoin()
        assertEquals(setOf(1, 2), started.toSet())
        assertEquals(setOf(1, 2), cleanedUp.toSet())
    }

    @Test
    fun fatalFetchErrorsEscapeTheWorkerPoolInsteadOfBecomingCatalogFailures() = runTest {
        val expected = AssertionError("fatal fetch failure")

        val actual = assertFailsWith<AssertionError> {
            homeCatalogFetchResults(
                requests = listOf(1),
                maxConcurrent = 1,
            ) { throw expected }.collect { }
        }

        assertEquals("fatal fetch failure", actual.message)
    }
}

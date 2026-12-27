package com.nuvio.app.features.search

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchCatalogFetchSchedulerTest {
    @Test
    fun providerFetchesStayBoundedAndFreedSlotsStartTheNextRequest() = runTest {
        val maxConcurrent = SEARCH_CATALOG_MAX_CONCURRENT_FETCHES
        val started = mutableListOf<Int>()
        val completed = mutableListOf<Int>()
        val holdRequests = List(maxConcurrent * 2) { CompletableDeferred<Unit>() }
        val loaders: List<suspend () -> Int> = (0 until maxConcurrent * 2).map { request ->
            suspend {
                started += request
                holdRequests[request].await()
                request
            }
        }

        val collector = backgroundScope.launch {
            searchCatalogFetchResults(loaders).collect { (index, result) ->
                assertTrue(result.isSuccess)
                assertEquals(index, result.getOrThrow())
                completed += index
            }
        }

        runCurrent()

        assertEquals((0 until maxConcurrent).toSet(), started.toSet())
        assertEquals(maxConcurrent, started.size)

        holdRequests.first().complete(Unit)
        runCurrent()

        assertEquals((0..maxConcurrent).toSet(), started.toSet())
        assertEquals(maxConcurrent + 1, started.size)

        holdRequests.drop(1).forEach { it.complete(Unit) }
        runCurrent()

        assertEquals((0 until maxConcurrent * 2).toSet(), started.toSet())
        assertEquals((0 until maxConcurrent * 2).toSet(), completed.toSet())
        assertEquals(maxConcurrent * 2, completed.size)

        collector.cancel()
        runCurrent()
    }

    @Test
    fun ordinaryProviderFailureDoesNotPreventLaterProvidersFromCompleting() = runTest {
        val loaders: List<suspend () -> String> = listOf(
            { throw IllegalStateException("provider unavailable") },
            { "healthy result" },
        )
        val results = mutableMapOf<Int, Result<String>>()

        searchCatalogFetchResults(loaders).collect { (index, result) ->
            results[index] = result
        }

        assertTrue(results.getValue(0).isFailure)
        assertEquals("healthy result", results.getValue(1).getOrThrow())
    }
}

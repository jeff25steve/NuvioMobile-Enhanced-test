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
        val holdFirstWave = List(maxConcurrent) { CompletableDeferred<Unit>() }
        val loaders: List<suspend () -> Int> = (0 until maxConcurrent * 2).map { request ->
            suspend {
                started += request
                if (request < maxConcurrent) holdFirstWave[request].await()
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

        assertEquals((0 until maxConcurrent).toList(), started)

        holdFirstWave.first().complete(Unit)
        runCurrent()

        assertEquals((0..maxConcurrent).toList(), started)

        holdFirstWave.drop(1).forEach { it.complete(Unit) }
        runCurrent()

        assertEquals((0 until maxConcurrent * 2).toList(), started)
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
        val results = mutableListOf<Pair<Int, Result<String>>>()

        searchCatalogFetchResults(loaders).collect { results += it }

        assertEquals(0, results[0].first)
        assertTrue(results[0].second.isFailure)
        assertEquals(1, results[1].first)
        assertEquals("healthy result", results[1].second.getOrThrow())
    }
}

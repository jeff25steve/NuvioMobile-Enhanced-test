package com.nuvio.app.features.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeCollectionHeroFallbackTest {
    @Test
    fun clearingCompletedFallbackPublishesEmptyOnce() = runTest {
        val fallback = HomeCollectionHeroFallback<String>(backgroundScope)
        val publications = mutableListOf<HomeCollectionHeroFallback.Snapshot<String>>()
        val publish = { publications.add(fallback.snapshot); Unit }
        fallback.refresh("collection", false, { listOf("poster") }, publish)
        runCurrent()
        assertEquals(listOf("poster"), fallback.snapshot.items)

        fallback.clear(publish)
        fallback.clear(publish)
        assertEquals(emptyList(), fallback.snapshot.items)
        assertFalse(fallback.snapshot.resolving)
        assertEquals(3, publications.size)
        assertEquals(fallback.snapshot, publications.last())
    }

    @Test
    fun clearingPendingFallbackRejectsLateCompletion() = runTest {
        val fallback = HomeCollectionHeroFallback<String>(backgroundScope)
        val gate = CompletableDeferred<List<String>>()
        val publications = mutableListOf<List<String>>()
        val publish = { publications.add(fallback.snapshot.items); Unit }
        fallback.refresh("collection", false, { withContext(NonCancellable) { gate.await() } }, publish)
        runCurrent()
        assertTrue(fallback.snapshot.resolving)

        fallback.clear(publish)
        gate.complete(listOf("obsolete"))
        runCurrent()
        assertEquals(emptyList(), fallback.snapshot.items)
        assertFalse(fallback.snapshot.resolving)
        assertEquals(listOf(emptyList(), emptyList()), publications)
    }

    @Test
    fun forcedSameKeyRefreshOwnsPublicationAndOrdinarySameKeyDeduplicates() = runTest {
        val fallback = HomeCollectionHeroFallback<String>(backgroundScope)
        val gate = CompletableDeferred<List<String>>()
        var loads = 0
        fallback.refresh("collection", false, {
            loads++
            withContext(NonCancellable) { gate.await() }
        }, {})
        runCurrent()
        fallback.refresh("collection", false, { error("duplicate load") }, {})
        fallback.refresh("collection", true, { loads++; listOf("fresh") }, {})
        runCurrent()
        gate.complete(listOf("obsolete"))
        runCurrent()
        assertEquals(2, loads)
        assertEquals(listOf("fresh"), fallback.snapshot.items)
        assertFalse(fallback.snapshot.resolving)
    }

    @Test
    fun cancelledCurrentLookupAllowsSameKeyRetry() = runTest {
        val fallback = HomeCollectionHeroFallback<String>(backgroundScope)
        fallback.refresh("collection", false, { throw CancellationException("provider cancelled") }, {})
        runCurrent()
        assertFalse(fallback.snapshot.resolving)
        assertEquals(null, fallback.snapshot.key)
        fallback.refresh("collection", false, { listOf("recovered") }, {})
        runCurrent()
        assertEquals(listOf("recovered"), fallback.snapshot.items)
    }
}

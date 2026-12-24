package com.nuvio.app.features.debrid

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DebridResolveFlightCacheTest {
    private val ready = DirectDebridResolveResult.Success("fixture", null, 1L)

    @Test
    fun cancelledFirstWaiterDoesNotRestartActiveResolve() = runTest {
        val cache = DebridResolveFlightCache(backgroundScope) { 0L }
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        suspend fun resolve(): DirectDebridResolveResult {
            calls++
            started.complete(Unit)
            finish.await()
            return ready
        }

        val first = async { cache.resolve("same", resolve = ::resolve) }
        started.await()
        first.cancelAndJoin()
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            cache.resolve("same", resolve = ::resolve)
        }
        finish.complete(Unit)

        assertEquals(ready, second.await())
        assertEquals(1, calls)
        assertEquals(ready, cache.cached("same"))
    }

    @Test
    fun joinedWaiterKeepsCompletedResultWhenOriginalWaiterCancels() = runTest {
        val cache = DebridResolveFlightCache(backgroundScope) { 0L }
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        suspend fun resolve(): DirectDebridResolveResult {
            calls++
            started.complete(Unit)
            finish.await()
            return ready
        }

        val first = async { cache.resolve("same", resolve = ::resolve) }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            cache.resolve("same", resolve = ::resolve)
        }
        first.cancelAndJoin()
        finish.complete(Unit)

        assertEquals(ready, second.await())
        assertEquals(ready, cache.cached("same"))
        assertEquals(ready, cache.resolve("same", resolve = ::resolve))
        assertEquals(1, calls)
    }

    @Test
    fun completedResultsKeepOnlyBoundedMostRecentlyUsedEntries() = runTest {
        val cache = DebridResolveFlightCache(backgroundScope) { 0L }
        repeat(256) { index -> cache.resolve("entry-$index") { ready } }
        assertEquals(ready, cache.cached("entry-0"))
        cache.resolve("new") { ready }

        assertNull(cache.cached("entry-1"))
        assertEquals(ready, cache.cached("entry-0"))
        assertEquals(ready, cache.cached("new"))
    }

    @Test
    fun failedResultCanRetryAndForceRefreshReplacesPositive() = runTest {
        var now = 0L
        val cache = DebridResolveFlightCache(backgroundScope) { now }
        assertEquals(DirectDebridResolveResult.Error, cache.resolve("same") { DirectDebridResolveResult.Error })
        assertNull(cache.cached("same"))
        assertEquals(ready, cache.resolve("same") { ready })
        assertEquals(ready, cache.resolve("same") { error("must use cached result") })
        val refreshed = ready.copy(url = "new fixture")
        assertEquals(refreshed, cache.resolve("same", forceRefresh = true) { refreshed })
        now += 15 * 60 * 1000L + 1
        assertNull(cache.cached("same"))
    }
}

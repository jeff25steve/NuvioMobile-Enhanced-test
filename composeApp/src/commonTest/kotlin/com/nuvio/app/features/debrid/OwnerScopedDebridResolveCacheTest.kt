package com.nuvio.app.features.debrid

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnerScopedDebridResolveCacheTest {
    private class SyntheticScope {
        val revision = MutableStateFlow(1L)
        fun grant(key: Long = revision.value, credential: String = "synthetic"): DebridResolverGrant<String> =
            DebridResolverGrant(key, credential, revision.map { Unit }) { action ->
                if (revision.value != key) false else { action(); true }
            }
    }

    @Test
    fun cacheHitsAreScopedToExactProfileAndCredentialRevisionEvenAfterAba() = runTest {
        val owner = SyntheticScope()
        val cache = OwnerScopedDebridResolveCache<String, String>(backgroundScope) { 0L }
        val a = owner.grant(1L, "synthetic A")
        val first = DirectDebridResolveResult.Success("fixture:A", null, 1)
        assertEquals(first, cache.resolve(a, "same") { credential ->
            assertEquals("synthetic A", credential); first
        })
        assertEquals(first, cache.cached(a, "same"))
        owner.revision.value = 2L
        cache.invalidateIfDetached()
        assertNull(cache.cached(a, "same"))
        val b = owner.grant(2L, "synthetic B")
        assertNull(cache.cached(b, "same"))
        owner.revision.value = 3L
        val again = owner.grant(3L, "synthetic A")
        assertNull(cache.cached(again, "same"))
        assertEquals(DirectDebridResolveResult.Stale, cache.resolve(a, "same") { error("stale credential admitted") })
    }

    @Test
    fun revokedWorkerCannotPublishOrReturnIntoReplacementOwner() = runTest {
        val owner = SyntheticScope()
        val cache = OwnerScopedDebridResolveCache<String, String>(backgroundScope) { 0L }
        val old = owner.grant()
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val waiter = async {
            cache.resolve(old, "same") {
                started.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
        }
        started.await()
        owner.revision.value = 2L
        cache.invalidateIfDetached()
        val fresh = owner.grant()
        val newResult = DirectDebridResolveResult.Success("fixture:new", null, 2)
        assertEquals(newResult, cache.resolve(fresh, "same") { newResult })
        assertEquals(DirectDebridResolveResult.Stale, waiter.await())
        cancelled.await()
        assertEquals(newResult, cache.cached(fresh, "same"))
        assertNull(cache.cached(old, "same"))
    }

    @Test
    fun callerCancellationDoesNotPublishDetachedOwnerResultOrSwallowCancellation() = runTest {
        val owner = SyntheticScope()
        val cache = OwnerScopedDebridResolveCache<String, String>(backgroundScope) { 0L }
        val grant = owner.grant()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val waiter = async {
            cache.resolve(grant, "same") {
                started.complete(Unit)
                finish.await()
                DirectDebridResolveResult.Success("fixture:late", null, 1)
            }
        }
        started.await()
        waiter.cancelAndJoin()
        assertTrue(waiter.isCancelled)
        owner.revision.value = 2L
        cache.invalidateIfDetached()
        finish.complete(Unit)
        assertNull(cache.cached(grant, "same"))
        assertNull(cache.cached(owner.grant(), "same"))
    }
}

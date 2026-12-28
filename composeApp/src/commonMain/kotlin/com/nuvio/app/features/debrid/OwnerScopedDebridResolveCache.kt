package com.nuvio.app.features.debrid

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val RESOLVE_CACHE_TTL_MS = 15L * 60L * 1000L

/**
 * Lookup and publication are under the original resolver lease, then the
 * short cache lock. Provider I/O and flight cancellation never hold these locks.
 * Existing first-waiter publication/cleanup is deliberately unchanged.
 */
internal class OwnerScopedDebridResolveCache<C : Any, K : Any>(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
) {
    private data class Cached(val result: DirectDebridResolveResult.Success, val cachedAtMs: Long)
    private data class Admission<T>(val result: T, val detached: List<Deferred<DirectDebridResolveResult>>)

    private val lock = SynchronizedObject()
    private var activeGrant: DebridResolverGrant<C>? = null
    private val resolvedCache = mutableMapOf<K, Cached>()
    private val inFlight = mutableMapOf<K, Deferred<DirectDebridResolveResult>>()

    private fun detachLocked(): List<Deferred<DirectDebridResolveResult>> {
        val detached = inFlight.values.toList()
        inFlight.clear()
        resolvedCache.clear()
        activeGrant = null
        return detached
    }

    private fun <T> withGrant(grant: DebridResolverGrant<C>, action: () -> T): T? {
        val admission = grant.readIfCurrent {
            synchronized(lock) {
                val detached = if (activeGrant?.key != grant.key) {
                    detachLocked().also { activeGrant = grant }
                } else emptyList()
                Admission(action(), detached)
            }
        } ?: return null
        admission.detached.forEach { it.cancel() }
        return admission.result
    }

    /** Called by opaque ownership notifications, never while holding the cache lock. */
    fun invalidateIfDetached() {
        val observed = synchronized(lock) { activeGrant } ?: return
        if (observed.isCurrent()) return
        val detached = synchronized(lock) {
            if (activeGrant !== observed) emptyList() else detachLocked()
        }
        detached.forEach { it.cancel() }
    }

    suspend fun resolve(
        grant: DebridResolverGrant<C>,
        key: K,
        forceRefresh: Boolean = false,
        resolve: suspend (C) -> DirectDebridResolveResult,
    ): DirectDebridResolveResult {
        var ownsResolve = false
        val newResolve = scope.async(start = CoroutineStart.LAZY) {
            grant.runWhileCurrent(resolve) ?: DirectDebridResolveResult.Stale
        }
        val active = withGrant(grant) {
            if (forceRefresh) resolvedCache.remove(key)
            cachedLocked(key)?.let { return@withGrant null to it }
            val existing = inFlight[key]
            if (existing != null) existing to null else {
                inFlight[key] = newResolve
                ownsResolve = true
                newResolve to null
            }
        }
        if (active == null) {
            newResolve.cancel()
            return DirectDebridResolveResult.Stale
        }
        active.second?.let { cached ->
            newResolve.cancel()
            return grant.readIfCurrent { cached } ?: DirectDebridResolveResult.Stale
        }
        val deferred = active.first ?: return DirectDebridResolveResult.Error
        if (!ownsResolve) newResolve.cancel()
        if (ownsResolve) deferred.start()
        return try {
            val result = deferred.await()
            if (ownsResolve && result is DirectDebridResolveResult.Success) {
                withGrant(grant) {
                    if (inFlight[key] === deferred) resolvedCache[key] = Cached(result, nowMs())
                }
            }
            grant.readIfCurrent { result } ?: DirectDebridResolveResult.Stale
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (!grant.isCurrent()) DirectDebridResolveResult.Stale else throw cancelled
        } finally {
            if (ownsResolve) synchronized(lock) {
                if (activeGrant?.key == grant.key && inFlight[key] === deferred) inFlight.remove(key)
            }
        }
    }

    fun cached(grant: DebridResolverGrant<C>, key: K): DirectDebridResolveResult.Success? =
        withGrant(grant) { cachedLocked(key) }

    private fun cachedLocked(key: K): DirectDebridResolveResult.Success? {
        val cached = resolvedCache[key] ?: return null
        val age = nowMs() - cached.cachedAtMs
        return if (age in 0..RESOLVE_CACHE_TTL_MS) cached.result else {
            resolvedCache.remove(key)
            null
        }
    }
}

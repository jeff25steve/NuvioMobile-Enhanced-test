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
private const val MAX_RESOLVED_CACHE_ENTRIES = 256

/**
 * Lookup and publication are under the original resolver lease, then the
 * short cache lock. Provider I/O and flight cancellation never hold these locks.
 * The worker owns publication and completion cleanup, never its first waiter.
 * Owner detachment still clears state before cancelling provider flights.
 */
internal class OwnerScopedDebridResolveCache<C : Any, K : Any>(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
) {
    private data class Cached(val result: DirectDebridResolveResult.Success, val cachedAtMs: Long)
    private data class Admission<T>(val result: T, val detached: List<Deferred<DirectDebridResolveResult>>)

    private val lock = SynchronizedObject()
    private var activeGrant: DebridResolverGrant<C>? = null
    private val resolvedCache = linkedMapOf<K, Cached>()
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
        val active = withGrant(grant) {
            if (forceRefresh) resolvedCache.remove(key)
            cachedLocked(key)?.let { return@withGrant null to it }
            val existing = inFlight[key]
            if (existing != null && !existing.isCompleted) existing to null else {
                // Lazy, so the worker and its identity are registered before provider I/O.
                lateinit var worker: Deferred<DirectDebridResolveResult>
                worker = scope.async(start = CoroutineStart.LAZY) {
                    val result = grant.runWhileCurrent(resolve) ?: DirectDebridResolveResult.Stale
                    if (result is DirectDebridResolveResult.Success) {
                        withGrant(grant) {
                            if (inFlight[key] === worker) putCachedLocked(key, result)
                        }
                    }
                    result
                }
                inFlight[key] = worker
                ownsResolve = true
                worker to null
            }
        } ?: return DirectDebridResolveResult.Stale
        active.second?.let { cached ->
            return grant.readIfCurrent { cached } ?: DirectDebridResolveResult.Stale
        }
        val deferred = active.first ?: return DirectDebridResolveResult.Error
        if (ownsResolve) {
            // Registration is outside the grant/cache locks: if the scope has already
            // cancelled this lazy worker, invokeOnCompletion may run immediately.
            // Only identity-checked map cleanup takes the lock, even on revocation.
            deferred.invokeOnCompletion {
                synchronized(lock) {
                    if (activeGrant?.key == grant.key && inFlight[key] === deferred) inFlight.remove(key)
                }
            }
            deferred.start()
        }
        return try {
            val result = deferred.await()
            grant.readIfCurrent { result } ?: DirectDebridResolveResult.Stale
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (!grant.isCurrent()) DirectDebridResolveResult.Stale else throw cancelled
        }
    }

    fun cached(grant: DebridResolverGrant<C>, key: K): DirectDebridResolveResult.Success? =
        withGrant(grant) { cachedLocked(key) }

    private fun cachedLocked(key: K): DirectDebridResolveResult.Success? {
        val cached = resolvedCache[key] ?: return null
        val age = nowMs() - cached.cachedAtMs
        return if (age in 0..RESOLVE_CACHE_TTL_MS) {
            // Refresh LRU position without changing the positive result's original TTL.
            resolvedCache.remove(key)
            resolvedCache[key] = cached
            cached.result
        } else {
            resolvedCache.remove(key)
            null
        }
    }

    private fun putCachedLocked(key: K, result: DirectDebridResolveResult.Success) {
        resolvedCache.remove(key)
        resolvedCache[key] = Cached(result, nowMs())
        if (resolvedCache.size > MAX_RESOLVED_CACHE_ENTRIES) {
            resolvedCache.remove(resolvedCache.keys.first())
        }
    }
}

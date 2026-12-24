package com.nuvio.app.features.debrid

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val DEBRID_RESOLVE_CACHE_TTL_MS = 15L * 60L * 1000L
private const val MAX_COMPLETED_RESOLVES = 256

/** The shared resolver, rather than its first waiter, owns publication and cleanup. */
internal class DebridResolveFlightCache(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
) {
    private data class Cached(
        val result: DirectDebridResolveResult.Success,
        val cachedAtMs: Long,
    )

    private val mutex = Mutex()
    private val resolvedCache = LinkedHashMap<String, Cached>()
    private val inFlight = mutableMapOf<String, Deferred<DirectDebridResolveResult>>()

    suspend fun resolve(
        key: String,
        forceRefresh: Boolean = false,
        resolve: suspend () -> DirectDebridResolveResult,
    ): DirectDebridResolveResult {
        val flight = mutex.withLock {
            if (forceRefresh) resolvedCache.remove(key)
            cachedLocked(key)?.let { return it }
            inFlight[key]?.let { return@withLock it }

            // Register before starting. Avoid creating a lazy coroutine for every joining
            // waiter, and do not leave a registration/start gap at a suspension point.
            lateinit var created: Deferred<DirectDebridResolveResult>
            created = scope.async(start = CoroutineStart.LAZY) {
                var success: DirectDebridResolveResult.Success? = null
                try {
                    val result = resolve()
                    currentCoroutineContext().ensureActive()
                    success = result as? DirectDebridResolveResult.Success
                    result
                } finally {
                    // Cleanup is bounded bookkeeping; no provider work runs in NonCancellable.
                    withContext(NonCancellable) {
                        mutex.withLock {
                            if (inFlight[key] === created) {
                                success?.let {
                                    resolvedCache[key] = Cached(it, nowMs())
                                    if (resolvedCache.size > MAX_COMPLETED_RESOLVES) {
                                        resolvedCache.remove(resolvedCache.keys.first())
                                    }
                                }
                                inFlight.remove(key)
                            }
                        }
                    }
                }
            }
            inFlight[key] = created
            if (!created.start()) inFlight.remove(key)
            created
        }
        // Cancelling a waiter must not remove or cancel another caller's shared work.
        return flight.await()
    }

    suspend fun cached(key: String): DirectDebridResolveResult.Success? =
        mutex.withLock { cachedLocked(key) }

    private fun cachedLocked(key: String): DirectDebridResolveResult.Success? {
        val cached = resolvedCache.remove(key) ?: return null
        val age = nowMs() - cached.cachedAtMs
        return if (age in 0..DEBRID_RESOLVE_CACHE_TTL_MS) {
            // Refresh LRU order without extending the result's original freshness.
            resolvedCache[key] = cached
            cached.result
        } else {
            null
        }
    }
}

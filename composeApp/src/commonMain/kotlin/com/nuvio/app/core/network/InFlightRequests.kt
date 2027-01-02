package com.nuvio.app.core.network

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Share only overlapping work. The first caller owns its job and deadline.
 * Followers keep their own deadlines and can retry admission if that job is
 * cancelled. Remove the key before notifying waiters, including on failure.
 * The bound limits retained keys. Overflow requests execute independently.
 */
internal class InFlightRequests<K, V>(private val maxEntries: Int = 64) {
    private val lock = SynchronizedObject()
    private val active = mutableMapOf<K, CompletableDeferred<V>>()

    suspend fun get(request: K, load: suspend () -> V): V {
        while (true) {
            currentCoroutineContext().ensureActive()
            var leader = false
            val flight = synchronized(lock) {
                active[request] ?: if (active.size < maxEntries) {
                    CompletableDeferred<V>().also {
                        active[request] = it
                        leader = true
                    }
                } else null
            }
            if (flight == null) return load()
            if (!leader) {
                try {
                    return flight.await()
                } catch (_: CancellationException) {
                    // A cancelled follower exits here; an independently active
                    // follower can replace the retired leader.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }

            try {
                val response = load()
                synchronized(lock) { active.remove(request) }
                flight.complete(response)
                return response
            } catch (failure: Throwable) {
                synchronized(lock) { active.remove(request) }
                flight.completeExceptionally(failure)
                throw failure
            }
        }
    }
}

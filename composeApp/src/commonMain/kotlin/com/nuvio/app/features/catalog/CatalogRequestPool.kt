package com.nuvio.app.features.catalog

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

/**
 * Coalesces only unfinished requests and cancels abandoned work when its last
 * consumer leaves. A cancelled consumer never cancels another live consumer.
 */
internal class CatalogRequestPool(
    private val scope: CoroutineScope,
    private val fetch: suspend (url: String, forceRefresh: Boolean) -> String,
) {
    private data class Key(val url: String, val forceRefresh: Boolean)
    private class Entry(val result: Deferred<String>, var waiters: Int = 0)

    private val mutex = Mutex()
    private val entries = mutableMapOf<Key, Entry>()

    suspend fun await(url: String, forceRefresh: Boolean): String {
        currentCoroutineContext().ensureActive()
        val key = Key(url, forceRefresh)
        val entry = mutex.withLock {
            val current = entries[key]?.takeUnless { it.result.isCompleted || it.result.isCancelled }
                ?: Entry(scope.async(start = CoroutineStart.LAZY) { fetch(url, forceRefresh) })
                    .also { entries[key] = it }
            current.waiters++
            current
        }
        val response = try {
            entry.result.await()
        } finally {
            // Cancellation must not skip the ownership release, including when
            // another waiter is concurrently joining the same key.
            withContext(NonCancellable) {
                val abandoned = mutex.withLock {
                    entry.waiters--
                    if (entry.waiters == 0 && entries[key] === entry) {
                        entries.remove(key)
                        true
                    } else {
                        false
                    }
                }
                // Do not invoke producer cancellation handlers under the mutex.
                if (abandoned) entry.result.cancel()
            }
        }
        currentCoroutineContext().ensureActive()
        return response
    }
}

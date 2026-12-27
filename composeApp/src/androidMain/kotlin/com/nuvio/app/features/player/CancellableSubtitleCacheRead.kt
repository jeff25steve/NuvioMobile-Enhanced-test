package com.nuvio.app.features.player

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A blocking HTTP response read is not itself a coroutine suspension point. Keep a structured
 * cancellation watcher on a different dispatcher so cancellation closes the call, including
 * while its response body is being copied. The read still unwinds before the caller cleans up.
 */
internal suspend fun <T> cancellableSubtitleCacheRead(
    cancelRead: () -> Unit,
    read: () -> T,
): T = coroutineScope {
    val readFinished = AtomicBoolean(false)
    val watcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!readFinished.get()) cancelRead()
        }
    }
    try {
        withContext(Dispatchers.IO) {
            try {
                read()
            } finally {
                readFinished.set(true)
            }
        }
    } catch (error: Exception) {
        // Closing the call may surface IOException; don't turn caller cancellation into a miss.
        currentCoroutineContext().ensureActive()
        throw error
    } finally {
        readFinished.set(true)
        watcher.cancel()
    }
}

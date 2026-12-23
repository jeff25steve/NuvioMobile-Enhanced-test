package com.nuvio.app.features.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * Runs per-series calendar lookups through a bounded structured worker pool.
 *
 * Every completed request is emitted as soon as it finishes. Results retain their source item,
 * so the single collector can update that series without relying on completion order.
 */
internal fun <T, R> libraryCalendarSeriesFetchResults(
    items: List<T>,
    maxConcurrent: Int,
    fetch: suspend (T) -> R,
): Flow<Pair<T, Result<R>>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    if (items.isEmpty()) return@channelFlow

    val workQueue = Channel<T>(capacity = maxConcurrent)
    launch {
        try {
            items.forEach { item -> workQueue.send(item) }
        } finally {
            workQueue.close()
        }
    }

    repeat(minOf(maxConcurrent, items.size)) {
        launch {
            for (item in workQueue) {
                val result = try {
                    Result.success(coroutineScope { fetch(item) })
                } catch (cancellation: CancellationException) {
                    // A provider timeout must not retire a worker with queued series.
                    currentCoroutineContext().ensureActive()
                    Result.failure(cancellation)
                } catch (error: Exception) {
                    Result.failure(error)
                }
                send(item to result)
            }
        }
    }
}

package com.nuvio.app.features.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.launch

internal const val CLOUD_METADATA_MAX_CONCURRENT_LOOKUPS = 4

/**
 * Runs independent metadata lookups with a fixed worker pool and emits each result as soon
 * as it completes. A slow title cannot hold up faster results in the same request batch.
 *
 * The caller may wrap fetch with a repository-wide Semaphore when multiple flows share a
 * remote-service budget. The local queue remains bounded to the worker count.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T, R : Any> cloudMetadataLookupResults(
    items: List<T>,
    maxConcurrent: Int = CLOUD_METADATA_MAX_CONCURRENT_LOOKUPS,
    fetch: suspend (T) -> R?,
): Flow<Pair<T, R?>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    if (items.isEmpty()) return@channelFlow

    val workQueue = Channel<T>(capacity = maxConcurrent)
    val output = this
    repeat(minOf(maxConcurrent, items.size)) {
        launch {
            try {
                for (item in workQueue) {
                    val result = try {
                        fetch(item)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    output.send(item to result)
                }
            } catch (cancelled: CancellationException) {
                // A cancelled child does not cancel the channelFlow producer automatically.
                // Abort the batch rather than strand queued titles or lose the cancellation.
                output.cancel(cancelled)
                throw cancelled
            }
        }
    }

    try {
        items.forEach { item -> workQueue.send(item) }
    } finally {
        workQueue.close()
    }
}

/** Flush on size, elapsed time, or normal completion, even if the next lookup is still blocked. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun <T> Flow<T>.collectCloudMetadataBatches(
    maxBatchSize: Int,
    flushIntervalMs: Long,
    publish: suspend (List<T>) -> Unit,
) = coroutineScope {
    require(maxBatchSize > 0)
    require(flushIntervalMs > 0)
    val results = produceIn(this)
    val batch = mutableListOf<T>()
    fun startTimer(): Deferred<Unit> = async(start = CoroutineStart.UNDISPATCHED) { delay(flushIntervalMs) }
    var timer: Deferred<Unit>? = startTimer()
    var done = false
    try {
        while (!done) {
            val flush = select<Boolean> {
                // Bias an expired deadline over continuously arriving results.
                timer?.onAwait { true }
                results.onReceiveCatching { result ->
                    if (result.isClosed) {
                        result.exceptionOrNull()?.let { throw it }
                        done = true
                        true
                    } else {
                        batch += result.getOrThrow()
                        timer == null || batch.size >= maxBatchSize
                    }
                }
            }
            if (flush) {
                timer?.cancel()
                timer = null
                if (batch.isNotEmpty()) {
                    publish(batch.toList())
                    batch.clear()
                    if (!done) timer = startTimer()
                }
                // If the deadline expired while empty, flush the next result immediately.
            }
        }
    } finally {
        timer?.cancel()
        results.cancel()
    }
}

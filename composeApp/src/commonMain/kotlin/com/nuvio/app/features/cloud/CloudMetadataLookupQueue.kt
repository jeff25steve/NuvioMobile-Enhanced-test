package com.nuvio.app.features.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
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
        }
    }

    try {
        items.forEach { item -> workQueue.send(item) }
    } finally {
        workQueue.close()
    }
}

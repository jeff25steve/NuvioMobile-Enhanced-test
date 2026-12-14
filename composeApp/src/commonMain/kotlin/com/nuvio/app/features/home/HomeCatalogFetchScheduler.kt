package com.nuvio.app.features.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * Runs Home catalog requests through a fixed worker pool.
 *
 * The single FIFO work queue assigns the next prioritized request to the next free worker.
 * Results are emitted as requests finish, while the number of active fetches stays bounded.
 */
internal fun <T, R> homeCatalogFetchResults(
    requests: List<T>,
    maxConcurrent: Int,
    fetch: suspend (T) -> R,
): Flow<Pair<T, Result<R>>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    if (requests.isEmpty()) return@channelFlow

    val workQueue = Channel<T>(capacity = maxConcurrent)
    val output = this
    repeat(minOf(maxConcurrent, requests.size)) {
        launch {
            for (request in workQueue) {
                val result = try {
                    Result.success(fetch(request))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    Result.failure(error)
                }
                output.send(request to result)
            }
        }
    }

    try {
        requests.forEach { request -> workQueue.send(request) }
    } finally {
        workQueue.close()
    }
}

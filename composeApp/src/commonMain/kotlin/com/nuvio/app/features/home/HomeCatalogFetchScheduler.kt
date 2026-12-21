package com.nuvio.app.features.home

import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligence
import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligenceRuntime
import com.nuvio.app.core.intelligence.LocalTaskKind
import com.nuvio.app.core.intelligence.TaskObservation
import com.nuvio.app.core.intelligence.TaskOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private data class QueuedHomeCatalogRequest<T>(
    val request: T,
    val enqueuedAt: TimeMark,
)

/**
 * Runs Home catalog requests through a fixed worker pool.
 *
 * The single FIFO work queue assigns the next prioritized request to the next free worker.
 * Results are emitted as requests finish, while the number of active fetches stays bounded.
 * Local intelligence observes timing only; it never changes queue order or worker concurrency.
 */
internal fun <T, R> homeCatalogFetchResults(
    requests: List<T>,
    maxConcurrent: Int,
    intelligence: LocalAdaptiveIntelligence = LocalAdaptiveIntelligenceRuntime.instance,
    fetch: suspend (T) -> R,
): Flow<Pair<T, Result<R>>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    if (requests.isEmpty()) return@channelFlow

    val workQueue = Channel<QueuedHomeCatalogRequest<T>>(capacity = maxConcurrent)
    val output = this
    repeat(minOf(maxConcurrent, requests.size)) {
        launch {
            for (queuedRequest in workQueue) {
                val startedAt = TimeSource.Monotonic.markNow()
                val queueWaitMillis = queuedRequest.enqueuedAt.elapsedNow().inWholeMilliseconds
                    .coerceAtLeast(0L)
                val result = try {
                    val value = fetch(queuedRequest.request)
                    intelligence.record(
                        TaskObservation(
                            kind = LocalTaskKind.HOME_CATALOG,
                            queueWaitMillis = queueWaitMillis,
                            executionMillis = startedAt.elapsedNow().inWholeMilliseconds,
                            outcome = TaskOutcome.SUCCESS,
                        ),
                    )
                    Result.success(value)
                } catch (cancellation: CancellationException) {
                    withContext(NonCancellable) {
                        LocalAdaptiveIntelligenceRuntime.instance.record(
                            TaskObservation(
                                kind = LocalTaskKind.HOME_CATALOG,
                                queueWaitMillis = queueWaitMillis,
                                executionMillis = startedAt.elapsedNow().inWholeMilliseconds,
                                outcome = TaskOutcome.CANCELLED,
                            ),
                        )
                    }
                    throw cancellation
                } catch (error: Exception) {
                    LocalAdaptiveIntelligenceRuntime.instance.record(
                        TaskObservation(
                            kind = LocalTaskKind.HOME_CATALOG,
                            queueWaitMillis = queueWaitMillis,
                            executionMillis = startedAt.elapsedNow().inWholeMilliseconds,
                            outcome = TaskOutcome.FAILURE,
                        ),
                    )
                    Result.failure(error)
                }
                output.send(queuedRequest.request to result)
            }
        }
    }

    try {
        requests.forEach { request ->
            workQueue.send(
                QueuedHomeCatalogRequest(
                    request = request,
                    enqueuedAt = TimeSource.Monotonic.markNow(),
                ),
            )
        }
    } finally {
        workQueue.close()
    }
}

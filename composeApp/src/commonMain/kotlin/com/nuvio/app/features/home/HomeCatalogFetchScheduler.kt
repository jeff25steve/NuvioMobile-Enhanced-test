package com.nuvio.app.features.home

import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligence
import com.nuvio.app.core.intelligence.LocalTaskKind
import com.nuvio.app.core.intelligence.MAX_SHADOW_TASKS_PER_COMPARISON
import com.nuvio.app.core.intelligence.TaskObservation
import com.nuvio.app.core.intelligence.TaskOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

internal const val HOME_CATALOG_FETCH_TIMEOUT_MILLIS = 30_000L
private const val HOME_CATALOG_FCFS_WAIT_OVERRUN_TARGET_MILLIS = 90_000L

/** k * (G - (3 - 2/k) * L), from the bounded-overtaking paper cited in the design doc. */
internal fun homeCatalogShadowOvertakeBudgetMillis(workerCount: Int): Long {
    require(workerCount > 0) { "workerCount must be greater than zero" }
    val workers = workerCount.toLong()
    return (workers * HOME_CATALOG_FCFS_WAIT_OVERRUN_TARGET_MILLIS -
        (3L * workers - 2L) * HOME_CATALOG_FETCH_TIMEOUT_MILLIS).coerceAtLeast(0L)
}

internal fun homeCatalogTaskKind(type: String): LocalTaskKind =
    when (type.trim().lowercase()) {
        "movie" -> LocalTaskKind.HOME_CATALOG_MOVIE
        "series" -> LocalTaskKind.HOME_CATALOG_SERIES
        else -> LocalTaskKind.HOME_CATALOG_OTHER
    }

// Search and other callers retain the uninstrumented FIFO path.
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
                    Result.success(coroutineScope { fetch(request) })
                } catch (cancellation: CancellationException) {
                    // A provider can cancel its own request without cancelling the pool.
                    // Keep the worker alive for queued requests, but never swallow caller cancellation.
                    currentCoroutineContext().ensureActive()
                    Result.failure(cancellation)
                } catch (error: Exception) {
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

/**
 * Runs Home catalog requests through a fixed FIFO worker pool.
 *
 * Instrumentation only measures. After the whole batch has finished, one bounded replay
 * compares FIFO with a shortest-predicted-first order. No diagnostic work competes with
 * fetches, and a cancelled batch is not evaluated.
 */
internal fun <T, R> homeCatalogFetchResults(
    requests: List<T>,
    maxConcurrent: Int,
    intelligence: LocalAdaptiveIntelligence,
    taskKind: (T) -> LocalTaskKind = { LocalTaskKind.HOME_CATALOG_OTHER },
    timeSource: TimeSource = TimeSource.Monotonic,
    fetch: suspend (T) -> R,
): Flow<Pair<T, Result<R>>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    if (requests.isEmpty()) return@channelFlow

    val output = this
    val workerCount = minOf(maxConcurrent, requests.size)
    val kinds = requests.map { request ->
        diagnosticsOrNull(intelligence) { taskKind(request) } ?: LocalTaskKind.HOME_CATALOG_OTHER
    }
    val estimates = diagnosticsOrNull(intelligence) { intelligence.snapshotEstimates() }
    // Each slot is written by one worker and read only after all workers have joined.
    val durations = LongArray(minOf(requests.size, MAX_SHADOW_TASKS_PER_COMPARISON)) { -1L }
    val batchStart = timeSource.markNow()

    coroutineScope {
        val workQueue = Channel<IndexedValue<T>>(capacity = workerCount)
        repeat(workerCount) {
            launch {
                for ((index, request) in workQueue) {
                    val queueWait = batchStart.elapsedNow().inWholeMilliseconds
                    val startedAt = timeSource.markNow()
                    suspend fun observe(outcome: TaskOutcome) {
                        val elapsed = startedAt.elapsedNow().inWholeMilliseconds
                        if (index < durations.size) durations[index] = elapsed
                        diagnosticsOrNull(intelligence) {
                            intelligence.record(
                                TaskObservation(kinds[index], queueWait, elapsed, outcome),
                            )
                        }
                    }

                    val result: Result<R> = try {
                        Result.success(coroutineScope { fetch(request) })
                    } catch (cancellation: CancellationException) {
                        if (!currentCoroutineContext().isActive) {
                            withContext(NonCancellable) { observe(TaskOutcome.CANCELLED) }
                            throw cancellation
                        }
                        // A request owns a child scope, so a request-local cancellation
                        // cannot cancel the worker. Preserve the existing failure result.
                        Result.failure(cancellation)
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    observe(if (result.isSuccess) TaskOutcome.SUCCESS else TaskOutcome.FAILURE)
                    output.send(request to result)
                }
            }
        }
        try {
            requests.withIndex().forEach { workQueue.send(it) }
        } finally {
            workQueue.close()
        }
    }

    if (estimates != null && durations.size > 1 && durations.all { it >= 0L }) {
        diagnosticsOrNull(intelligence) {
            intelligence.evaluateBatch(
                kinds = kinds.subList(0, durations.size),
                actualMillis = durations,
                estimates = estimates,
                workerCount = workerCount,
                maxOvertakeWorkMillis = homeCatalogShadowOvertakeBudgetMillis(workerCount),
            )
        }
    }
}

/** Diagnostics must never fail a fetch. Cancellation and fatal errors still propagate. */
private suspend inline fun <V> diagnosticsOrNull(
    intelligence: LocalAdaptiveIntelligence,
    block: () -> V,
): V? =
    try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        intelligence.recordInstrumentationFailure()
        null
    }

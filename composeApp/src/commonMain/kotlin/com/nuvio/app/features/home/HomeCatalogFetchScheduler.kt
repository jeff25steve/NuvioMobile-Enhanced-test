package com.nuvio.app.features.home

import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligence
import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligenceRuntime
import com.nuvio.app.core.intelligence.LocalTaskKind
import com.nuvio.app.core.intelligence.MAX_SHADOW_TASKS_PER_COMPARISON
import com.nuvio.app.core.intelligence.ShadowTask
import com.nuvio.app.core.intelligence.TaskObservation
import com.nuvio.app.core.intelligence.TaskOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal const val HOME_CATALOG_FETCH_TIMEOUT_MILLIS = 30_000L
internal const val MAX_HOME_CATALOG_SHADOW_RECHECKS_PER_BATCH = 8
private const val HOME_CATALOG_FCFS_WAIT_OVERRUN_TARGET_MILLIS = 90_000L

/**
 * Derives the bounded-overtaking work budget from the 2026 per-job wait-bound formula.
 * With the Home fetch timeout as L and a 90-second target over FCFS, this yields 60 seconds
 * of later-job work for the supported worker counts. It is an estimate-only shadow budget here.
 */
internal fun homeCatalogShadowOvertakeBudgetMillis(workerCount: Int): Long {
    require(workerCount > 0) { "workerCount must be greater than zero" }
    val workers = workerCount.toLong()
    val multiserverAllowance = (3L * workers - 2L) * HOME_CATALOG_FETCH_TIMEOUT_MILLIS
    return (workers * HOME_CATALOG_FCFS_WAIT_OVERRUN_TARGET_MILLIS - multiserverAllowance)
        .coerceAtLeast(0L)
}

private data class QueuedHomeCatalogRequest<T>(
    val request: T,
    val sequence: Long,
    val taskKind: LocalTaskKind,
    val enqueuedAt: TimeMark,
)

private data class PendingHomeCatalogShadowRequest(
    val sequence: Long,
    val taskKind: LocalTaskKind,
    val enqueuedAt: TimeMark,
)

/**
 * Maps provider content types to low-cardinality task classes. Unknown types deliberately
 * share one fallback class; no catalog, addon, profile, URL, or media identifier is retained.
 */
internal fun homeCatalogTaskKind(type: String): LocalTaskKind =
    when (type.trim().lowercase()) {
        "movie" -> LocalTaskKind.HOME_CATALOG_MOVIE
        "series" -> LocalTaskKind.HOME_CATALOG_SERIES
        else -> LocalTaskKind.HOME_CATALOG_OTHER
    }

/**
 * Runs Home catalog requests through the existing fixed FIFO worker pool.
 *
 * Timing observations and candidate comparisons are local and advisory. The queue still receives
 * requests in caller-provided order, and candidate ordering never selects, delays, or cancels work.
 */
internal fun <T, R> homeCatalogFetchResults(
    requests: List<T>,
    maxConcurrent: Int,
    intelligence: LocalAdaptiveIntelligence = LocalAdaptiveIntelligenceRuntime.instance,
    taskKind: (T) -> LocalTaskKind = { LocalTaskKind.HOME_CATALOG },
    shadowCompare: suspend (List<ShadowTask>, Int, Long) -> Unit = { tasks, workers, budget ->
        intelligence.compareShadow(tasks, workers, budget)
        Unit
    },
    recordObservation: suspend (TaskObservation) -> Unit = { observation ->
        intelligence.record(observation)
    },
    fetch: suspend (T) -> R,
): Flow<Pair<T, Result<R>>> = channelFlow {
    require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    if (requests.isEmpty()) return@channelFlow

    // The shadow model examines a bounded prefix only. Its descriptors contain a sequence number,
    // a coarse task class, and a monotonic timestamp; request objects never enter the engine.
    val shadowRequestCount = minOf(requests.size, MAX_SHADOW_TASKS_PER_COMPARISON)
    val pendingShadowRequests = ArrayList<PendingHomeCatalogShadowRequest>(shadowRequestCount)
    for (index in 0 until shadowRequestCount) {
        val request = requests[index]
        pendingShadowRequests += PendingHomeCatalogShadowRequest(
            sequence = index.toLong(),
            taskKind = classifyTaskKindSafely(intelligence, taskKind, request),
            enqueuedAt = TimeSource.Monotonic.markNow(),
        )
    }

    val shadowLock = SynchronizedObject()
    val dispatchedShadowSequences = mutableSetOf<Long>()
    var shadowRecheckCount = 0
    val workQueue = Channel<QueuedHomeCatalogRequest<T>>(capacity = maxConcurrent)
    val output = this

    if (pendingShadowRequests.size > 1) {
        val initialComparison = pendingShadowRequests.map { pending ->
            ShadowTask(pending.taskKind, pending.sequence, waitingMillis = 0L)
        }
        output.launch {
            runShadowDiagnosticsSafely(intelligence) {
                shadowCompare(
                    initialComparison,
                    maxConcurrent,
                    homeCatalogShadowOvertakeBudgetMillis(maxConcurrent),
                )
            }
        }
    }

    repeat(minOf(maxConcurrent, requests.size)) {
        launch {
            for (queuedRequest in workQueue) {
                if (queuedRequest.sequence < MAX_SHADOW_TASKS_PER_COMPARISON) {
                    // This critical section is deliberately synchronous and tiny: no shadow
                    // work may suspend or reorder a worker between FIFO dequeue and fetch start.
                    val dispatchedSnapshot = synchronized(shadowLock) {
                        dispatchedShadowSequences += queuedRequest.sequence
                        if (shadowRecheckCount >= MAX_HOME_CATALOG_SHADOW_RECHECKS_PER_BATCH) {
                            null
                        } else {
                            shadowRecheckCount++
                            dispatchedShadowSequences.toSet()
                        }
                    }
                    if (dispatchedSnapshot != null) {
                        output.launch {
                            runShadowDiagnosticsSafely(intelligence) {
                                val pendingTasks = pendingShadowRequests
                                    .asSequence()
                                    .filterNot { shadowRequest ->
                                        shadowRequest.sequence in dispatchedSnapshot
                                    }
                                    .map { shadowRequest ->
                                        ShadowTask(
                                            kind = shadowRequest.taskKind,
                                            sequence = shadowRequest.sequence,
                                            waitingMillis = shadowRequest.enqueuedAt.elapsedNow().inWholeMilliseconds
                                                .coerceAtLeast(0L),
                                        )
                                    }
                                    .toList()
                                if (pendingTasks.size > 1) {
                                    shadowCompare(
                                        pendingTasks,
                                        maxConcurrent,
                                        homeCatalogShadowOvertakeBudgetMillis(maxConcurrent),
                                    )
                                }
                            }
                        }
                    }
                }

                val startedAt = TimeSource.Monotonic.markNow()
                val queueWaitMillis = queuedRequest.enqueuedAt.elapsedNow().inWholeMilliseconds
                    .coerceAtLeast(0L)
                val result: Result<R> = try {
                    Result.success(fetch(queuedRequest.request))
                } catch (cancellation: CancellationException) {
                    withContext(NonCancellable) {
                        recordObservationSafely(
                            intelligence = intelligence,
                            recordObservation = recordObservation,
                            observation = TaskObservation(
                                kind = queuedRequest.taskKind,
                                queueWaitMillis = queueWaitMillis,
                                executionMillis = startedAt.elapsedNow().inWholeMilliseconds,
                                outcome = TaskOutcome.CANCELLED,
                            ),
                        )
                    }
                    throw cancellation
                } catch (error: Exception) {
                    Result.failure(error)
                }

                val outcome = if (result.isSuccess) TaskOutcome.SUCCESS else TaskOutcome.FAILURE
                recordObservationSafely(
                    intelligence = intelligence,
                    recordObservation = recordObservation,
                    observation = TaskObservation(
                        kind = queuedRequest.taskKind,
                        queueWaitMillis = queueWaitMillis,
                        executionMillis = startedAt.elapsedNow().inWholeMilliseconds,
                        outcome = outcome,
                    ),
                )
                output.send(queuedRequest.request to result)
            }
        }
    }

    try {
        requests.forEachIndexed { index, request ->
            workQueue.send(
                QueuedHomeCatalogRequest(
                    request = request,
                    sequence = index.toLong(),
                    taskKind = pendingShadowRequests.getOrNull(index)?.taskKind
                        ?: classifyTaskKindSafely(intelligence, taskKind, request),
                    enqueuedAt = TimeSource.Monotonic.markNow(),
                ),
            )
        }
    } finally {
        workQueue.close()
    }
}

private suspend fun <T> classifyTaskKindSafely(
    intelligence: LocalAdaptiveIntelligence,
    taskKind: (T) -> LocalTaskKind,
    request: T,
): LocalTaskKind =
    try {
        taskKind(request)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        recordInstrumentationFailureSafely(intelligence)
        LocalTaskKind.HOME_CATALOG_OTHER
    }

private suspend fun runShadowDiagnosticsSafely(
    intelligence: LocalAdaptiveIntelligence,
    diagnostics: suspend () -> Unit,
) {
    try {
        diagnostics()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        recordInstrumentationFailureSafely(intelligence)
    }
}

private suspend fun recordObservationSafely(
    intelligence: LocalAdaptiveIntelligence,
    recordObservation: suspend (TaskObservation) -> Unit,
    observation: TaskObservation,
) {
    try {
        recordObservation(observation)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        recordInstrumentationFailureSafely(intelligence)
    }
}

private suspend fun recordInstrumentationFailureSafely(
    intelligence: LocalAdaptiveIntelligence,
) {
    try {
        intelligence.recordInstrumentationFailure()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        // Failure accounting is best-effort; do not make diagnostics a production dependency.
    }
}

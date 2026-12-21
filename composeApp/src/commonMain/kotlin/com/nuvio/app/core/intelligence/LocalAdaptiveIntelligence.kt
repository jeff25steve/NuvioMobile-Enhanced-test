package com.nuvio.app.core.intelligence

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Coarse task classes are the only identity this engine accepts. */
internal enum class LocalTaskKind(val coldStartMillis: Long) {
    HOME_CATALOG_MOVIE(3_000L),
    HOME_CATALOG_SERIES(3_000L),
    HOME_CATALOG_OTHER(3_000L),
}

internal enum class TaskOutcome { SUCCESS, FAILURE, CANCELLED }

internal data class TaskObservation(
    val kind: LocalTaskKind,
    val queueWaitMillis: Long,
    val executionMillis: Long,
    val outcome: TaskOutcome,
)

internal data class TaskEstimate(
    val sampleCount: Int,
    val durationSampleCount: Int,
    val executionMillis: Long,
    val meanQueueWaitMillis: Long,
    val meanAbsoluteErrorMillis: Long,
    val failureCount: Int,
    val cancellationCount: Int,
)

/** Immutable estimates taken before a batch starts, so a batch never predicts itself. */
internal class EstimateSnapshot(private val millisByKind: LongArray) {
    fun millisFor(kind: LocalTaskKind): Long = millisByKind[kind.ordinal]
}

internal data class ShadowDiagnostics(
    val batchCount: Int = 0,
    val taskCount: Int = 0,
    val changedPositionCount: Int = 0,
    val guardFireCount: Int = 0,
    val instrumentationFailureCount: Int = 0,
    /** Sums over batches. Divide by batchCount for means. */
    val fifoMeanFlowSumMillis: Long = 0L,
    val guardedMeanFlowSumMillis: Long = 0L,
    val fifoPriorityReadySumMillis: Long = 0L,
    val guardedPriorityReadySumMillis: Long = 0L,
    val worstExtraWaitMillis: Long = 0L,
    val lastReplay: BatchReplay? = null,
)

/**
 * Process-local, fixed-size statistics. No persistence, network, or per-request history.
 * Nothing here can influence which request production code runs next.
 */
internal class LocalAdaptiveIntelligence {
    private class Aggregate {
        var sampleCount = 0
        var durationSampleCount = 0
        var executionEwma = 0.0
        var queueWaitEwma = 0.0
        var errorEwma = 0.0
        var errorSampleCount = 0
        var failureCount = 0
        var cancellationCount = 0
    }

    private val mutex = Mutex()
    private val aggregates = Array(LocalTaskKind.entries.size) { Aggregate() }
    private var totals = ShadowDiagnostics()

    suspend fun record(observation: TaskObservation) {
        val queueWait = observation.queueWaitMillis.coerceIn(0L, MAX_QUEUE_WAIT_MILLIS)
        val execution = observation.executionMillis.coerceIn(1L, MAX_EXECUTION_MILLIS)

        mutex.withLock {
            val a = aggregates[observation.kind.ordinal]
            a.queueWaitEwma = ewma(a.queueWaitEwma, queueWait.toDouble(), a.sampleCount > 0)
            a.sampleCount = increment(a.sampleCount)

            when (observation.outcome) {
                TaskOutcome.CANCELLED -> a.cancellationCount = increment(a.cancellationCount)
                TaskOutcome.SUCCESS -> train(a, observation.kind, execution)
                TaskOutcome.FAILURE -> {
                    a.failureCount = increment(a.failureCount)
                    // A fast failure (offline, HTTP 500) must not make a class look cheap.
                    // A slow one (timeout) really did occupy a worker, so it may raise it.
                    if (execution > currentEstimate(a, observation.kind)) {
                        train(a, observation.kind, execution)
                    }
                }
            }
        }
    }

    suspend fun recordInstrumentationFailure() = mutex.withLock {
        totals = totals.copy(
            instrumentationFailureCount = increment(totals.instrumentationFailureCount),
        )
    }

    suspend fun estimate(kind: LocalTaskKind): TaskEstimate = mutex.withLock {
        val a = aggregates[kind.ordinal]
        TaskEstimate(
            sampleCount = a.sampleCount,
            durationSampleCount = a.durationSampleCount,
            executionMillis = currentEstimate(a, kind),
            meanQueueWaitMillis = a.queueWaitEwma.toLong(),
            meanAbsoluteErrorMillis = a.errorEwma.toLong(),
            failureCount = a.failureCount,
            cancellationCount = a.cancellationCount,
        )
    }

    /** Learned values are used only once a class has enough samples. */
    suspend fun snapshotEstimates(): EstimateSnapshot = mutex.withLock {
        EstimateSnapshot(
            LongArray(LocalTaskKind.entries.size) { index ->
                val kind = LocalTaskKind.entries[index]
                val a = aggregates[index]
                if (a.durationSampleCount >= MIN_DURATION_SAMPLES_FOR_ADAPTIVE_RANKING) {
                    currentEstimate(a, kind)
                } else {
                    kind.coldStartMillis
                }
            },
        )
    }

    /** Replays one finished batch using the durations that were actually measured. */
    suspend fun evaluateBatch(
        kinds: List<LocalTaskKind>,
        actualMillis: LongArray,
        estimates: EstimateSnapshot,
        workerCount: Int,
        maxOvertakeWorkMillis: Long,
    ): BatchReplay {
        // Pure computation, deliberately outside the lock.
        val replay = replayBatch(
            predictedMillis = LongArray(kinds.size) { estimates.millisFor(kinds[it]) },
            actualMillis = actualMillis,
            workerCount = workerCount,
            maxOvertakeWorkMillis = maxOvertakeWorkMillis,
        )
        mutex.withLock {
            totals = totals.copy(
                batchCount = increment(totals.batchCount),
                taskCount = (totals.taskCount + kinds.size).coerceAtMost(MAX_COUNT),
                changedPositionCount =
                    (totals.changedPositionCount + replay.changedPositions).coerceAtMost(MAX_COUNT),
                guardFireCount =
                    (totals.guardFireCount + replay.guardFireCount).coerceAtMost(MAX_COUNT),
                fifoMeanFlowSumMillis = totals.fifoMeanFlowSumMillis + replay.fifo.meanFlowMillis,
                guardedMeanFlowSumMillis =
                    totals.guardedMeanFlowSumMillis + replay.guarded.meanFlowMillis,
                fifoPriorityReadySumMillis =
                    totals.fifoPriorityReadySumMillis + replay.fifo.priorityReadyMillis,
                guardedPriorityReadySumMillis =
                    totals.guardedPriorityReadySumMillis + replay.guarded.priorityReadyMillis,
                worstExtraWaitMillis =
                    maxOf(totals.worstExtraWaitMillis, replay.guarded.maxExtraWaitMillis),
                lastReplay = replay,
            )
        }
        return replay
    }

    suspend fun shadowDiagnostics(): ShadowDiagnostics = mutex.withLock { totals }

    private fun train(a: Aggregate, kind: LocalTaskKind, sample: Long) {
        // Error is measured against what would have been predicted before this sample.
        val error = kotlin.math.abs(sample - currentEstimate(a, kind)).toDouble()
        a.errorEwma = ewma(a.errorEwma, error, a.errorSampleCount > 0)
        a.errorSampleCount = increment(a.errorSampleCount)

        val previous = a.executionEwma
        a.executionEwma = if (a.durationSampleCount == 0) {
            sample.toDouble()
        } else {
            // One outlier in either direction has limited influence.
            val bounded = sample.toDouble().coerceIn(previous * 0.5, maxOf(previous * 4.0, 1_000.0))
            ewma(previous, bounded, true)
        }
        a.durationSampleCount = increment(a.durationSampleCount)
    }

    private fun currentEstimate(a: Aggregate, kind: LocalTaskKind): Long =
        if (a.durationSampleCount == 0) kind.coldStartMillis else a.executionEwma.toLong()

    private fun ewma(previous: Double, sample: Double, hasPrevious: Boolean): Double =
        if (hasPrevious) previous + (sample - previous) * EWMA_ALPHA else sample

    private fun increment(value: Int): Int = (value + 1).coerceAtMost(MAX_COUNT)

    private companion object {
        const val EWMA_ALPHA = 0.25
        const val MAX_COUNT = 1_000_000
        const val MAX_QUEUE_WAIT_MILLIS = 120_000L
    }
}

internal const val MIN_DURATION_SAMPLES_FOR_ADAPTIVE_RANKING = 3
internal const val MAX_EXECUTION_MILLIS = 120_000L
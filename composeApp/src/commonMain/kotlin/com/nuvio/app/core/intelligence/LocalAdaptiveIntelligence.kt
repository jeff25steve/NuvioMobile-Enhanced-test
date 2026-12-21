package com.nuvio.app.core.intelligence

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coarse task classes are deliberately the only identity accepted by this engine.
 * Request objects, media identifiers, URLs, addon identifiers and account data never enter it.
 */
enum class LocalTaskKind(
    val basePriority: Int,
    val coldStartMillis: Long,
) {
    PLAYBACK_START(basePriority = 100, coldStartMillis = 1_000),
    DETAIL_OPEN(basePriority = 80, coldStartMillis = 1_500),
    HOME_CATALOG(basePriority = 40, coldStartMillis = 3_000),
    HOME_CATALOG_MOVIE(basePriority = 40, coldStartMillis = 3_000),
    HOME_CATALOG_SERIES(basePriority = 40, coldStartMillis = 3_000),
    HOME_CATALOG_OTHER(basePriority = 40, coldStartMillis = 3_000),
    BACKGROUND_ENRICHMENT(basePriority = 10, coldStartMillis = 5_000),
}

/**
 * Limits both CPU spent sorting candidate work and the transient task descriptors
 * retained by callers for one shadow comparison.
 */
internal const val MAX_SHADOW_TASKS_PER_COMPARISON = 128

enum class TaskOutcome { SUCCESS, FAILURE, CANCELLED }

data class TaskObservation(
    val kind: LocalTaskKind,
    val queueWaitMillis: Long,
    val executionMillis: Long,
    val outcome: TaskOutcome,
)

data class TaskEstimate(
    val kind: LocalTaskKind,
    val sampleCount: Int,
    val executionMillis: Long,
    val meanQueueWaitMillis: Long,
    val failureCount: Int,
    val cancellationCount: Int,
)

data class ShadowTask(
    val kind: LocalTaskKind,
    val sequence: Long,
    val waitingMillis: Long,
)

data class ShadowComparison(
    val baselineOrder: List<Long>,
    val candidateOrder: List<Long>,
    val changedPositions: Int,
)

data class ShadowDiagnostics(
    val comparisonCount: Int,
    val comparedTaskCount: Int,
    val changedPositionCount: Int,
)

/**
 * Process-local adaptive statistics and deterministic candidate scheduling.
 *
 * State is fixed-size: one aggregate slot per LocalTaskKind. No individual event is retained,
 * no disk or network API is used, and all caller-supplied durations are clamped before use.
 * The candidate policy is advisory only; callers must continue executing their baseline order.
 */
class LocalAdaptiveIntelligence {
    private data class Aggregate(
        var sampleCount: Int = 0,
        var executionEwmaMillis: Double = 0.0,
        var queueWaitEwmaMillis: Double = 0.0,
        var failureCount: Int = 0,
        var cancellationCount: Int = 0,
    )

    private val mutex = Mutex()
    private val aggregates = Array(LocalTaskKind.entries.size) { Aggregate() }
    private var shadowComparisonCount = 0
    private var shadowComparedTaskCount = 0
    private var shadowChangedPositionCount = 0

    suspend fun record(observation: TaskObservation) {
        val queueWait = observation.queueWaitMillis.coerceIn(0L, MAX_QUEUE_WAIT_MILLIS)
        val execution = observation.executionMillis.coerceIn(1L, MAX_EXECUTION_MILLIS)

        mutex.withLock {
            val aggregate = aggregates[observation.kind.ordinal]
            aggregate.sampleCount = (aggregate.sampleCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
            aggregate.queueWaitEwmaMillis = updateEwma(
                previous = aggregate.queueWaitEwmaMillis,
                sample = queueWait.toDouble(),
                hasPrevious = aggregate.sampleCount > 1,
            )

            when (observation.outcome) {
                TaskOutcome.SUCCESS -> aggregate.executionEwmaMillis = updateExecutionEstimate(
                    aggregate.executionEwmaMillis,
                    execution,
                    hasPrevious = aggregate.sampleCount > 1,
                )
                TaskOutcome.FAILURE -> {
                    aggregate.failureCount = (aggregate.failureCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
                    aggregate.executionEwmaMillis = updateExecutionEstimate(
                        aggregate.executionEwmaMillis,
                        execution,
                        hasPrevious = aggregate.sampleCount > 1,
                    )
                }
                TaskOutcome.CANCELLED -> {
                    aggregate.cancellationCount =
                        (aggregate.cancellationCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
                }
            }
        }
    }

    suspend fun estimate(kind: LocalTaskKind): TaskEstimate = mutex.withLock {
        val aggregate = aggregates[kind.ordinal]
        TaskEstimate(
            kind = kind,
            sampleCount = aggregate.sampleCount,
            executionMillis = aggregate.executionEwmaMillis
                .takeIf { it > 0.0 }
                ?.toLong()
                ?: kind.coldStartMillis,
            meanQueueWaitMillis = aggregate.queueWaitEwmaMillis.toLong(),
            failureCount = aggregate.failureCount,
            cancellationCount = aggregate.cancellationCount,
        )
    }

    suspend fun shadowDiagnostics(): ShadowDiagnostics = mutex.withLock {
        ShadowDiagnostics(
            comparisonCount = shadowComparisonCount,
            comparedTaskCount = shadowComparedTaskCount,
            changedPositionCount = shadowChangedPositionCount,
        )
    }

    suspend fun compareShadow(tasks: List<ShadowTask>): ShadowComparison {
        val comparisonTasks = tasks.take(MAX_SHADOW_TASKS_PER_COMPARISON)
        if (comparisonTasks.isEmpty()) return ShadowComparison(emptyList(), emptyList(), 0)

        val estimates = mutex.withLock {
            LocalTaskKind.entries.associateWith { kind ->
                aggregates[kind.ordinal].executionEwmaMillis
                    .takeIf { it > 0.0 }
                    ?.toLong()
                    ?: kind.coldStartMillis
            }
        }
        val baseline = comparisonTasks.map(ShadowTask::sequence)
        val candidate = comparisonTasks
            .sortedWith(
                compareByDescending<ShadowTask> { task ->
                    val ageBonusBuckets = task.waitingMillis
                        .coerceIn(0L, MAX_AGE_BONUS_MILLIS) / AGE_BONUS_INTERVAL_MILLIS
                    task.kind.basePriority.toLong() * PRIORITY_SCALE +
                        ageBonusBuckets * PRIORITY_SCALE
                }
                    .thenBy { estimates.getValue(it.kind) }
                    .thenBy(ShadowTask::sequence),
            )
            .map(ShadowTask::sequence)

        val changedPositions = baseline.indices.count { baseline[it] != candidate[it] }
        mutex.withLock {
            shadowComparisonCount = (shadowComparisonCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
            shadowComparedTaskCount =
                (shadowComparedTaskCount + comparisonTasks.size).coerceAtMost(MAX_SAMPLE_COUNT)
            shadowChangedPositionCount =
                (shadowChangedPositionCount + changedPositions).coerceAtMost(MAX_SAMPLE_COUNT)
        }

        return ShadowComparison(baseline, candidate, changedPositions)
    }

    private fun updateExecutionEstimate(
        previous: Double,
        sampleMillis: Long,
        hasPrevious: Boolean,
    ): Double {
        if (!hasPrevious || previous <= 0.0) return sampleMillis.toDouble()
        val boundedSample = sampleMillis.toDouble().coerceAtMost(
            (previous * MAX_OUTLIER_MULTIPLIER).coerceAtLeast(MIN_OUTLIER_CEILING_MILLIS),
        )
        return updateEwma(previous, boundedSample, hasPrevious = true)
    }

    private fun updateEwma(previous: Double, sample: Double, hasPrevious: Boolean): Double {
        if (!hasPrevious) return sample
        return previous + (sample - previous) * EWMA_ALPHA
    }

    private companion object {
        const val EWMA_ALPHA = 0.25
        const val MAX_SAMPLE_COUNT = 1_000_000
        const val MAX_QUEUE_WAIT_MILLIS = 60_000L
        const val MAX_EXECUTION_MILLIS = 120_000L
        const val MIN_OUTLIER_CEILING_MILLIS = 1_000.0
        const val MAX_OUTLIER_MULTIPLIER = 4.0
        const val PRIORITY_SCALE = 1_000L
        const val AGE_BONUS_INTERVAL_MILLIS = 1_000L
        const val MAX_AGE_BONUS_MILLIS = 120_000L
    }
}

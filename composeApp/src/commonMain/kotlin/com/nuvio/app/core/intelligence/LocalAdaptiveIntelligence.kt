package com.nuvio.app.core.intelligence

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coarse task classes are deliberately the only identity accepted by this engine.
 * Request objects, media identifiers, URLs, addon identifiers and account data never enter it.
 */
internal enum class LocalTaskKind(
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
internal const val DEFAULT_SHADOW_OVERTAKE_WORK_BUDGET_MILLIS = 60_000L
internal const val MIN_DURATION_SAMPLES_FOR_ADAPTIVE_RANKING = 3

// Shared bounds used by the estimator and the file-local shadow replay helpers.
private const val MAX_EXECUTION_MILLIS = 120_000L
private const val MAX_AGE_BONUS_MILLIS = 120_000L

internal enum class TaskOutcome { SUCCESS, FAILURE, CANCELLED }

internal data class TaskObservation(
    val kind: LocalTaskKind,
    val queueWaitMillis: Long,
    val executionMillis: Long,
    val outcome: TaskOutcome,
)

internal data class TaskEstimate(
    val kind: LocalTaskKind,
    val sampleCount: Int,
    val durationSampleCount: Int,
    val executionMillis: Long,
    val meanQueueWaitMillis: Long,
    val failureCount: Int,
    val cancellationCount: Int,
)

/** Anonymous descriptor for one shadow task; sequence is its stable FIFO ordinal. */
internal data class ShadowTask(
    val kind: LocalTaskKind,
    val sequence: Long,
    val waitingMillis: Long,
)

internal data class ShadowScheduleEstimate(
    val meanFlowTimeMillis: Long = 0L,
    val maximumQueueWaitMillis: Long = 0L,
    val maximumExtraWaitOverFifoMillis: Long = 0L,
)

internal data class ShadowComparison(
    val baselineOrder: List<Long>,
    val candidateOrder: List<Long>,
    val guardedCandidateOrder: List<Long>,
    val changedPositions: Int,
    val guardedChangedPositions: Int,
    val guardFireCount: Int,
    val baselineEstimate: ShadowScheduleEstimate,
    val candidateEstimate: ShadowScheduleEstimate,
    val guardedEstimate: ShadowScheduleEstimate,
)

internal data class ShadowDiagnostics(
    val comparisonCount: Int,
    val comparedTaskCount: Int,
    val changedPositionCount: Int,
    val guardedChangedPositionCount: Int,
    val guardFireCount: Int,
    val instrumentationFailureCount: Int,
    val lastBaselineEstimate: ShadowScheduleEstimate,
    val lastCandidateEstimate: ShadowScheduleEstimate,
    val lastGuardedEstimate: ShadowScheduleEstimate,
)

/**
 * Process-local adaptive statistics and deterministic candidate scheduling.
 *
 * State is fixed-size: one aggregate slot per LocalTaskKind. No individual event is retained,
 * no disk or network API is used, and all caller-supplied durations are clamped before use.
 * The candidate policy is advisory only; callers must continue executing their baseline order.
 */
internal class LocalAdaptiveIntelligence {
    private data class Aggregate(
        var sampleCount: Int = 0,
        var durationSampleCount: Int = 0,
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
    private var shadowGuardedChangedPositionCount = 0
    private var shadowGuardFireCount = 0
    private var instrumentationFailureCount = 0
    private var lastBaselineEstimate = ShadowScheduleEstimate()
    private var lastCandidateEstimate = ShadowScheduleEstimate()
    private var lastGuardedEstimate = ShadowScheduleEstimate()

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
                TaskOutcome.SUCCESS -> {
                    aggregate.durationSampleCount =
                        (aggregate.durationSampleCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
                    aggregate.executionEwmaMillis = updateExecutionEstimate(
                        aggregate.executionEwmaMillis,
                        execution,
                        hasPrevious = aggregate.durationSampleCount > 1,
                    )
                }
                TaskOutcome.FAILURE -> {
                    aggregate.failureCount = (aggregate.failureCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
                    aggregate.durationSampleCount =
                        (aggregate.durationSampleCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
                    aggregate.executionEwmaMillis = updateExecutionEstimate(
                        aggregate.executionEwmaMillis,
                        execution,
                        hasPrevious = aggregate.durationSampleCount > 1,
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
            durationSampleCount = aggregate.durationSampleCount,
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
            guardedChangedPositionCount = shadowGuardedChangedPositionCount,
            guardFireCount = shadowGuardFireCount,
            instrumentationFailureCount = instrumentationFailureCount,
            lastBaselineEstimate = lastBaselineEstimate,
            lastCandidateEstimate = lastCandidateEstimate,
            lastGuardedEstimate = lastGuardedEstimate,
        )
    }

    /**
     * Records only the occurrence count of a failed best-effort diagnostic write.
     * No exception text, stack trace, task identity, or provider data is retained.
     */
    suspend fun recordInstrumentationFailure() {
        mutex.withLock {
            instrumentationFailureCount =
                (instrumentationFailureCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
        }
    }

    suspend fun compareShadow(
        tasks: List<ShadowTask>,
        workerCount: Int = 1,
        maxOvertakeWorkMillis: Long = DEFAULT_SHADOW_OVERTAKE_WORK_BUDGET_MILLIS,
    ): ShadowComparison {
        require(workerCount > 0) { "workerCount must be greater than zero" }
        require(maxOvertakeWorkMillis >= 0L) { "maxOvertakeWorkMillis must not be negative" }
        val comparisonTasks = tasks.take(MAX_SHADOW_TASKS_PER_COMPARISON)
        if (comparisonTasks.isEmpty()) {
            return ShadowComparison(
                baselineOrder = emptyList(),
                candidateOrder = emptyList(),
                guardedCandidateOrder = emptyList(),
                changedPositions = 0,
                guardedChangedPositions = 0,
                guardFireCount = 0,
                baselineEstimate = ShadowScheduleEstimate(),
                candidateEstimate = ShadowScheduleEstimate(),
                guardedEstimate = ShadowScheduleEstimate(),
            )
        }

        // Sequence values are the stable FIFO identity used by all shadow replay maps.
        // Reject malformed or reordered descriptors before building indexes or changing diagnostics.
        for (index in 1 until comparisonTasks.size) {
            require(comparisonTasks[index - 1].sequence < comparisonTasks[index].sequence) {
                "Shadow task sequence values must be strictly increasing in FIFO order"
            }
        }

        val estimates = mutex.withLock {
            LocalTaskKind.entries.associateWith { kind ->
                val aggregate = aggregates[kind.ordinal]
                aggregate.executionEwmaMillis
                    .takeIf {
                        aggregate.durationSampleCount >= MIN_DURATION_SAMPLES_FOR_ADAPTIVE_RANKING &&
                            it > 0.0
                    }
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

        val guarded = applyShadowOvertakeGuard(
            tasks = comparisonTasks,
            candidateOrder = candidate,
            estimates = estimates,
            workerCount = workerCount.coerceAtMost(comparisonTasks.size),
            maxOvertakeWorkMillis = maxOvertakeWorkMillis,
        )
        val changedPositions = baseline.indices.count { baseline[it] != candidate[it] }
        val baselineSimulation = simulateShadowSchedule(
            tasks = comparisonTasks,
            order = baseline,
            estimates = estimates,
            workerCount = workerCount.coerceAtMost(comparisonTasks.size),
        )
        val candidateSimulation = simulateShadowSchedule(
            tasks = comparisonTasks,
            order = candidate,
            estimates = estimates,
            workerCount = workerCount.coerceAtMost(comparisonTasks.size),
        )
        val guardedSimulation = simulateShadowSchedule(
            tasks = comparisonTasks,
            order = guarded.order,
            estimates = estimates,
            workerCount = workerCount.coerceAtMost(comparisonTasks.size),
        )
        val baselineEstimate = baselineSimulation.toEstimate(baselineSimulation.queueWaitBySequence)
        val candidateEstimate = candidateSimulation.toEstimate(baselineSimulation.queueWaitBySequence)
        val guardedEstimate = guardedSimulation.toEstimate(baselineSimulation.queueWaitBySequence)
        val guardedChangedPositions =
            baseline.indices.count { baseline[it] != guarded.order[it] }

        mutex.withLock {
            shadowComparisonCount = (shadowComparisonCount + 1).coerceAtMost(MAX_SAMPLE_COUNT)
            shadowComparedTaskCount =
                (shadowComparedTaskCount + comparisonTasks.size).coerceAtMost(MAX_SAMPLE_COUNT)
            shadowChangedPositionCount =
                (shadowChangedPositionCount + changedPositions).coerceAtMost(MAX_SAMPLE_COUNT)
            shadowGuardedChangedPositionCount =
                (shadowGuardedChangedPositionCount + guardedChangedPositions).coerceAtMost(MAX_SAMPLE_COUNT)
            shadowGuardFireCount =
                (shadowGuardFireCount + guarded.guardFireCount).coerceAtMost(MAX_SAMPLE_COUNT)
            lastBaselineEstimate = baselineEstimate
            lastCandidateEstimate = candidateEstimate
            lastGuardedEstimate = guardedEstimate
        }

        return ShadowComparison(
            baselineOrder = baseline,
            candidateOrder = candidate,
            guardedCandidateOrder = guarded.order,
            changedPositions = changedPositions,
            guardedChangedPositions = guardedChangedPositions,
            guardFireCount = guarded.guardFireCount,
            baselineEstimate = baselineEstimate,
            candidateEstimate = candidateEstimate,
            guardedEstimate = guardedEstimate,
        )
    }

    private fun updateExecutionEstimate(
        previous: Double,
        sampleMillis: Long,
        hasPrevious: Boolean,
    ): Double {
        if (!hasPrevious || previous <= 0.0) return sampleMillis.toDouble()
        // A single unexpectedly short duration must not make a long task look cheap.
        // Repeated fast observations can still move the EWMA down over successive samples.
        val boundedSample = sampleMillis.toDouble().coerceIn(
            (previous * MIN_OUTLIER_SAMPLE_FRACTION).coerceAtLeast(1.0),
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
        const val MIN_OUTLIER_CEILING_MILLIS = 1_000.0
        const val MIN_OUTLIER_SAMPLE_FRACTION = 0.5
        const val MAX_OUTLIER_MULTIPLIER = 4.0
        const val PRIORITY_SCALE = 1_000L
        const val AGE_BONUS_INTERVAL_MILLIS = 1_000L
    }
}


private data class RunningShadowTask(
    val sequence: Long,
    val completionMillis: Long,
    val estimatedExecutionMillis: Long,
)

private data class GuardedShadowOrder(
    val order: List<Long>,
    val guardFireCount: Int,
)

/**
 * Replays a non-preemptive, work-conserving candidate queue with a work-based overtake guard.
 *
 * When a later-arriving task completes while an earlier task is still waiting, its estimated
 * execution time is charged to that earlier task. Once the accumulated work reaches the budget,
 * the earliest eligible task is selected before the base policy can overtake it again.
 *
 * This is a shadow estimate based on historical class means, not a formal runtime guarantee:
 * the published bound requires actual completion costs. Production scheduling is not changed.
 */
private fun applyShadowOvertakeGuard(
    tasks: List<ShadowTask>,
    candidateOrder: List<Long>,
    estimates: Map<LocalTaskKind, Long>,
    workerCount: Int,
    maxOvertakeWorkMillis: Long,
): GuardedShadowOrder {
    if (tasks.isEmpty()) return GuardedShadowOrder(emptyList(), 0)

    val pending = tasks.associateBy(ShadowTask::sequence).toMutableMap()
    val candidateRanks = candidateOrder.withIndex().associate { (index, sequence) ->
        sequence to index
    }
    val overtakenWorkMillis = mutableMapOf<Long, Long>()
    val running = mutableListOf<RunningShadowTask>()
    val selectedOrder = ArrayList<Long>(tasks.size)
    var currentTimeMillis = 0L
    var guardFireCount = 0

    while (pending.isNotEmpty() || running.isNotEmpty()) {
        while (running.size < workerCount && pending.isNotEmpty()) {
            val eligible = pending.keys
                .asSequence()
                .filter { sequence ->
                    (overtakenWorkMillis[sequence] ?: 0L) >= maxOvertakeWorkMillis
                }
                .minOrNull()

            val selectedSequence = if (eligible != null) {
                guardFireCount++
                eligible
            } else {
                pending.keys.minByOrNull { sequence ->
                    candidateRanks[sequence] ?: Int.MAX_VALUE
                } ?: break
            }

            val selected = pending.remove(selectedSequence) ?: continue
            val executionMillis = estimates.getValue(selected.kind)
                .coerceIn(1L, MAX_EXECUTION_MILLIS)
            selectedOrder += selectedSequence
            running += RunningShadowTask(
                sequence = selectedSequence,
                completionMillis = saturatedAdd(currentTimeMillis, executionMillis),
                estimatedExecutionMillis = executionMillis,
            )
        }

        if (running.isEmpty()) break

        currentTimeMillis = running.minOf(RunningShadowTask::completionMillis)
        val completed = running.filter { it.completionMillis == currentTimeMillis }
        running.removeAll(completed.toSet())

        completed.forEach { completedTask ->
            pending.keys.forEach { waitingSequence ->
                if (waitingSequence < completedTask.sequence) {
                    overtakenWorkMillis[waitingSequence] = saturatedAdd(
                        overtakenWorkMillis[waitingSequence] ?: 0L,
                        completedTask.estimatedExecutionMillis,
                    )
                }
            }
        }
    }

    return GuardedShadowOrder(selectedOrder, guardFireCount)
}

private fun saturatedAdd(first: Long, second: Long): Long =
    if (second > Long.MAX_VALUE - first) Long.MAX_VALUE else first + second


private data class ShadowScheduleSimulation(
    val totalFlowTimeMillis: Long,
    val maximumQueueWaitMillis: Long,
    val queueWaitBySequence: Map<Long, Long>,
    val taskCount: Int,
)

private fun simulateShadowSchedule(
    tasks: List<ShadowTask>,
    order: List<Long>,
    estimates: Map<LocalTaskKind, Long>,
    workerCount: Int,
): ShadowScheduleSimulation {
    if (tasks.isEmpty()) {
        return ShadowScheduleSimulation(
            totalFlowTimeMillis = 0L,
            maximumQueueWaitMillis = 0L,
            queueWaitBySequence = emptyMap(),
            taskCount = 0,
        )
    }

    val tasksBySequence = tasks.associateBy(ShadowTask::sequence)
    val workerAvailableAtMillis = LongArray(workerCount.coerceAtLeast(1))
    val queueWaitBySequence = mutableMapOf<Long, Long>()
    var totalFlowTimeMillis = 0L
    var maximumQueueWaitMillis = 0L

    order.forEach { sequence ->
        val task = tasksBySequence[sequence] ?: return@forEach
        val workerIndex = workerAvailableAtMillis.indices.minByOrNull { index ->
            workerAvailableAtMillis[index]
        } ?: 0
        val startDelayMillis = workerAvailableAtMillis[workerIndex]
        val elapsedQueueWaitMillis = task.waitingMillis.coerceIn(0L, MAX_AGE_BONUS_MILLIS)
        val queueWaitMillis = saturatedAdd(elapsedQueueWaitMillis, startDelayMillis)
        val executionMillis = estimates.getValue(task.kind).coerceIn(1L, MAX_EXECUTION_MILLIS)
        val flowTimeMillis = saturatedAdd(queueWaitMillis, executionMillis)

        queueWaitBySequence[sequence] = queueWaitMillis
        totalFlowTimeMillis = saturatedAdd(totalFlowTimeMillis, flowTimeMillis)
        maximumQueueWaitMillis = maxOf(maximumQueueWaitMillis, queueWaitMillis)
        workerAvailableAtMillis[workerIndex] =
            saturatedAdd(startDelayMillis, executionMillis)
    }

    return ShadowScheduleSimulation(
        totalFlowTimeMillis = totalFlowTimeMillis,
        maximumQueueWaitMillis = maximumQueueWaitMillis,
        queueWaitBySequence = queueWaitBySequence,
        taskCount = queueWaitBySequence.size,
    )
}

private fun ShadowScheduleSimulation.toEstimate(
    fifoQueueWaitBySequence: Map<Long, Long>,
): ShadowScheduleEstimate {
    val maximumExtraWaitOverFifoMillis = queueWaitBySequence.maxOfOrNull { (sequence, queueWait) ->
        (queueWait - (fifoQueueWaitBySequence[sequence] ?: queueWait)).coerceAtLeast(0L)
    } ?: 0L

    return ShadowScheduleEstimate(
        meanFlowTimeMillis = if (taskCount == 0) 0L else totalFlowTimeMillis / taskCount,
        maximumQueueWaitMillis = maximumQueueWaitMillis,
        maximumExtraWaitOverFifoMillis = maximumExtraWaitOverFifoMillis,
    )
}

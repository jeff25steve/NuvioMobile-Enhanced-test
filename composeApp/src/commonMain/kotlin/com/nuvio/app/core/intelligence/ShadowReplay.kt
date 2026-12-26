package com.nuvio.app.core.intelligence

/** Bounds the CPU and memory spent on one replay (it is O(n^2) in this value). */
internal const val MAX_SHADOW_TASKS_PER_COMPARISON = 128

/** The first rows of Home. Requests arrive already sorted by visibility priority. */
internal const val SHADOW_PRIORITY_TASK_COUNT = 4

internal data class ReplayMetrics(
    val order: List<Int>,
    val meanFlowMillis: Long,
    val maxQueueWaitMillis: Long,
    val maxExtraWaitMillis: Long,
    /** When the last of the highest-priority requests finishes. */
    val priorityReadyMillis: Long,
)

internal data class BatchReplay(
    val fifo: ReplayMetrics,
    val candidate: ReplayMetrics,
    val guarded: ReplayMetrics,
    val changedPositions: Int,
    val guardFireCount: Int,
)

private class Run(
    val order: List<Int>,
    val start: LongArray,
    val guardFires: Int,
)

/**
 * All tasks arrive together. Index is FIFO position. The candidate runs the shortest
 * predicted task first; time advances by the measured duration.
 */
internal fun replayBatch(
    predictedMillis: LongArray,
    actualMillis: LongArray,
    workerCount: Int,
    maxOvertakeWorkMillis: Long,
): BatchReplay {
    require(predictedMillis.size == actualMillis.size)
    require(predictedMillis.size <= MAX_SHADOW_TASKS_PER_COMPARISON)
    require(workerCount > 0)
    require(maxOvertakeWorkMillis >= 0L)

    val actual = LongArray(actualMillis.size) { actualMillis[it].coerceIn(1L, MAX_EXECUTION_MILLIS) }
    val fifoOrder = actual.indices.toList()
    // sortedBy is stable, so equal predictions keep FIFO order.
    val shortestFirst = fifoOrder.sortedBy { predictedMillis[it] }

    val fifo = simulate(fifoOrder, actual, workerCount, budget = null)
    val candidate = simulate(shortestFirst, actual, workerCount, budget = null)
    val guarded = simulate(shortestFirst, actual, workerCount, maxOvertakeWorkMillis)

    fun metrics(run: Run): ReplayMetrics {
        var flow = 0L
        var maxWait = 0L
        var maxExtra = 0L
        var priorityReady = 0L
        for (i in actual.indices) {
            val finish = run.start[i] + actual[i]
            flow += finish
            maxWait = maxOf(maxWait, run.start[i])
            maxExtra = maxOf(maxExtra, run.start[i] - fifo.start[i])
            if (i < SHADOW_PRIORITY_TASK_COUNT) priorityReady = maxOf(priorityReady, finish)
        }
        return ReplayMetrics(
            order = run.order,
            meanFlowMillis = if (actual.isEmpty()) 0L else flow / actual.size,
            maxQueueWaitMillis = maxWait,
            maxExtraWaitMillis = maxExtra,
            priorityReadyMillis = priorityReady,
        )
    }

    return BatchReplay(
        fifo = metrics(fifo),
        candidate = metrics(candidate),
        guarded = metrics(guarded),
        changedPositions = fifoOrder.indices.count { fifoOrder[it] != guarded.order[it] },
        guardFireCount = guarded.guardFires,
    )
}

/** Non-preemptive, work-conserving. A null budget disables the overtake guard. */
private fun simulate(preference: List<Int>, actual: LongArray, workers: Int, budget: Long?): Run {
    val size = actual.size
    val start = LongArray(size)
    val started = BooleanArray(size)
    val overtaken = LongArray(size)
    val order = ArrayList<Int>(size)
    val running = ArrayList<Int>(minOf(workers, size))
    var now = 0L
    var fires = 0

    while (order.size < size || running.isNotEmpty()) {
        while (running.size < workers && order.size < size) {
            var next = -1
            if (budget != null) {
                next = (0 until size).firstOrNull { !started[it] && overtaken[it] >= budget } ?: -1
                if (next >= 0) fires++
            }
            if (next < 0) next = preference.first { !started[it] }
            started[next] = true
            start[next] = now
            order += next
            running += next
        }
        now = running.minOf { start[it] + actual[it] }
        val finished = running.filter { start[it] + actual[it] == now }
        running.removeAll(finished.toSet())
        for (done in finished) {
            for (waiting in 0 until done) {
                if (!started[waiting]) overtaken[waiting] += actual[done]
            }
        }
    }
    return Run(order, start, fires)
}
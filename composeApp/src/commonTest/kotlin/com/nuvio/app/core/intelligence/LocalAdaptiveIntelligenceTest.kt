package com.nuvio.app.core.intelligence

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val MOVIE = LocalTaskKind.HOME_CATALOG_MOVIE
private val SERIES = LocalTaskKind.HOME_CATALOG_SERIES

private fun sample(millis: Long, outcome: TaskOutcome = TaskOutcome.SUCCESS) =
    TaskObservation(MOVIE, 0, millis, outcome)

class LocalAdaptiveIntelligenceTest {
    @Test
    fun coldStartUsesDefault() = runTest {
        val estimate = LocalAdaptiveIntelligence().estimate(MOVIE)
        assertEquals(0, estimate.sampleCount)
        assertEquals(3_000L, estimate.executionMillis)
    }

    @Test
    fun fastFailuresDoNotLowerTheEstimate() = runTest {
        val engine = LocalAdaptiveIntelligence()
        repeat(3) { engine.record(sample(4_000)) }
        repeat(20) { engine.record(sample(5, TaskOutcome.FAILURE)) }
        assertEquals(4_000L, engine.estimate(MOVIE).executionMillis)
        assertEquals(20, engine.estimate(MOVIE).failureCount)
    }

    @Test
    fun slowFailuresRaiseTheEstimate() = runTest {
        val engine = LocalAdaptiveIntelligence()
        repeat(3) { engine.record(sample(4_000)) }
        engine.record(sample(30_000, TaskOutcome.FAILURE))
        assertTrue(engine.estimate(MOVIE).executionMillis > 4_000L)
    }

    @Test
    fun oneFastOutlierHasLimitedInfluence() = runTest {
        val engine = LocalAdaptiveIntelligence()
        repeat(3) { engine.record(sample(4_000)) }
        engine.record(sample(1))
        assertEquals(3_500L, engine.estimate(MOVIE).executionMillis)
    }

    @Test
    fun extremeValuesAreClamped() = runTest {
        val engine = LocalAdaptiveIntelligence()
        engine.record(TaskObservation(MOVIE, Long.MAX_VALUE, Long.MAX_VALUE, TaskOutcome.SUCCESS))
        assertEquals(120_000L, engine.estimate(MOVIE).executionMillis)
        assertEquals(120_000L, engine.estimate(MOVIE).meanQueueWaitMillis)
    }

    @Test
    fun learnedValueNeedsThreeSamples() = runTest {
        val engine = LocalAdaptiveIntelligence()
        repeat(2) { engine.record(sample(100)) }
        assertEquals(3_000L, engine.snapshotEstimates().millisFor(MOVIE))
        engine.record(sample(100))
        assertEquals(100L, engine.snapshotEstimates().millisFor(MOVIE))
    }

    @Test
    fun cancellationDoesNotTrainDuration() = runTest {
        val engine = LocalAdaptiveIntelligence()
        engine.record(sample(1, TaskOutcome.CANCELLED))
        assertEquals(0, engine.estimate(MOVIE).durationSampleCount)
        assertEquals(1, engine.estimate(MOVIE).cancellationCount)
    }

    @Test
    fun parallelWritersLoseNothing() = runTest {
        val engine = LocalAdaptiveIntelligence()
        withContext(Dispatchers.Default) {
            List(8) { async { repeat(500) { engine.record(sample(50)) } } }.awaitAll()
        }
        assertEquals(4_000, engine.estimate(MOVIE).sampleCount)
    }

    @Test
    fun singleWorkerGuardTradesMeanForFairness() {
        val millis = longArrayOf(30_000, 25_000, 25_000, 25_000, 25_000)
        val replay = replayBatch(millis, millis, workerCount = 1, maxOvertakeWorkMillis = 60_000)
        assertEquals(listOf(1, 2, 3, 4, 0), replay.candidate.order)
        assertEquals(listOf(1, 2, 3, 0, 4), replay.guarded.order)
        assertEquals(80_000L, replay.fifo.meanFlowMillis)
        assertEquals(76_000L, replay.candidate.meanFlowMillis)
        assertEquals(77_000L, replay.guarded.meanFlowMillis)
        assertEquals(75_000L, replay.guarded.maxExtraWaitMillis)
        assertEquals(105_000L, replay.fifo.priorityReadyMillis)
        assertEquals(105_000L, replay.guarded.priorityReadyMillis)
    }

    @Test
    fun twoWorkerGuardLimitsExtraWait() {
        val millis = longArrayOf(30_000, 25_000, 25_000, 25_000, 25_000, 25_000, 25_000)
        val replay = replayBatch(millis, millis, workerCount = 2, maxOvertakeWorkMillis = 60_000)
        assertEquals(listOf(1, 2, 3, 4, 0, 5, 6), replay.guarded.order)
        assertEquals(75_000L, replay.candidate.maxExtraWaitMillis)
        assertEquals(50_000L, replay.guarded.maxExtraWaitMillis)
    }

    @Test
    fun wrongPredictionsAreScoredWithActualDurations() {
        val replay = replayBatch(
            predictedMillis = longArrayOf(5_000, 100),
            actualMillis = longArrayOf(100, 5_000),
            workerCount = 1,
            maxOvertakeWorkMillis = 60_000,
        )
        assertEquals(2_600L, replay.fifo.meanFlowMillis)
        assertEquals(5_050L, replay.candidate.meanFlowMillis)
    }

    @Test
    fun emptyReplayAndOversizedInput() {
        val empty = replayBatch(longArrayOf(), longArrayOf(), 1, 0)
        assertEquals(0L, empty.fifo.meanFlowMillis)
        val big = LongArray(MAX_SHADOW_TASKS_PER_COMPARISON + 1) { 1L }
        assertFailsWith<IllegalArgumentException> { replayBatch(big, big, 1, 0) }
    }

    @Test
    fun evaluationAccumulates() = runTest {
        val engine = LocalAdaptiveIntelligence()
        repeat(2) {
            engine.evaluateBatch(
                listOf(SERIES, MOVIE), longArrayOf(200, 100), engine.snapshotEstimates(), 1, 60_000,
            )
        }
        assertEquals(2, engine.shadowDiagnostics().batchCount)
        assertEquals(4, engine.shadowDiagnostics().taskCount)
    }
}
package com.nuvio.app.core.intelligence

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalAdaptiveIntelligenceTest {
    @Test
    fun `cold start uses safe task class defaults`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)

        assertEquals(0, estimate.sampleCount)
        assertEquals(LocalTaskKind.HOME_CATALOG.coldStartMillis, estimate.executionMillis)
        assertEquals(0L, estimate.meanQueueWaitMillis)
    }

    @Test
    fun `observations update bounded duration estimates and aggregate outcomes`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        intelligence.record(TaskObservation(LocalTaskKind.HOME_CATALOG, 120, 1_000, TaskOutcome.SUCCESS))
        intelligence.record(TaskObservation(LocalTaskKind.HOME_CATALOG, 280, 2_000, TaskOutcome.FAILURE))
        intelligence.record(TaskObservation(LocalTaskKind.HOME_CATALOG, 0, 0, TaskOutcome.CANCELLED))

        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)
        assertEquals(3, estimate.sampleCount)
        assertEquals(1, estimate.failureCount)
        assertEquals(1, estimate.cancellationCount)
        assertTrue(estimate.executionMillis in 1_000L..2_000L)
        assertTrue(estimate.meanQueueWaitMillis in 100L..200L)
    }

    @Test
    fun `extreme observations cannot poison future estimates`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        intelligence.record(TaskObservation(LocalTaskKind.DETAIL_OPEN, 10, 500, TaskOutcome.SUCCESS))
        intelligence.record(
            TaskObservation(
                LocalTaskKind.DETAIL_OPEN,
                Long.MAX_VALUE,
                Long.MAX_VALUE,
                TaskOutcome.SUCCESS,
            ),
        )

        val estimate = intelligence.estimate(LocalTaskKind.DETAIL_OPEN)
        assertTrue(estimate.executionMillis <= 2_000L)
        assertTrue(estimate.meanQueueWaitMillis <= 60_000L)
    }

    @Test
    fun `single unusually short observation cannot sharply lower the learned estimate`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        repeat(3) {
            intelligence.record(
                TaskObservation(
                    LocalTaskKind.DETAIL_OPEN,
                    queueWaitMillis = 0,
                    executionMillis = 4_000,
                    outcome = TaskOutcome.SUCCESS,
                ),
            )
        }

        val establishedEstimate = intelligence.estimate(LocalTaskKind.DETAIL_OPEN).executionMillis
        intelligence.record(
            TaskObservation(
                LocalTaskKind.DETAIL_OPEN,
                queueWaitMillis = 0,
                executionMillis = 1,
                outcome = TaskOutcome.SUCCESS,
            ),
        )

        val estimateAfterOutlier = intelligence.estimate(LocalTaskKind.DETAIL_OPEN).executionMillis
        assertEquals(4_000L, establishedEstimate)
        assertTrue(estimateAfterOutlier >= 3_400L)

        repeat(6) {
            intelligence.record(
                TaskObservation(
                    LocalTaskKind.DETAIL_OPEN,
                    queueWaitMillis = 0,
                    executionMillis = 250,
                    outcome = TaskOutcome.SUCCESS,
                ),
            )
        }
        val estimateAfterRepeatedFastObservations =
            intelligence.estimate(LocalTaskKind.DETAIL_OPEN).executionMillis
        assertTrue(estimateAfterRepeatedFastObservations < 2_000L)
    }

    @Test
    fun `shadow ranking preserves stable order for equivalent tasks`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val comparison = intelligence.compareShadow(
            listOf(
                ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = 4, waitingMillis = 0),
                ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = 5, waitingMillis = 0),
                ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = 6, waitingMillis = 0),
            ),
        )

        assertEquals(listOf(4L, 5L, 6L), comparison.baselineOrder)
        assertEquals(comparison.baselineOrder, comparison.candidateOrder)
        assertEquals(0, comparison.changedPositions)
    }

    @Test
    fun `duplicate sequence identities are rejected without recording diagnostics`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        var rejected = false

        try {
            intelligence.compareShadow(
                listOf(
                    ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 7, waitingMillis = 0),
                    ShadowTask(LocalTaskKind.HOME_CATALOG_SERIES, sequence = 7, waitingMillis = 1_000),
                ),
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue(rejected)
        val diagnostics = intelligence.shadowDiagnostics()
        assertEquals(0, diagnostics.comparisonCount)
        assertEquals(0, diagnostics.comparedTaskCount)
    }

    @Test
    fun `out of order sequence identities are rejected without recording diagnostics`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        var rejected = false

        try {
            intelligence.compareShadow(
                listOf(
                    ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 8, waitingMillis = 0),
                    ShadowTask(LocalTaskKind.HOME_CATALOG_SERIES, sequence = 7, waitingMillis = 1_000),
                ),
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue(rejected)
        val diagnostics = intelligence.shadowDiagnostics()
        assertEquals(0, diagnostics.comparisonCount)
        assertEquals(0, diagnostics.comparedTaskCount)
    }

    @Test
    fun `aged background work gains priority over fresh catalogue work`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val comparison = intelligence.compareShadow(
            listOf(
                ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = 1, waitingMillis = 0),
                ShadowTask(LocalTaskKind.BACKGROUND_ENRICHMENT, sequence = 2, waitingMillis = 60_000),
            ),
        )

        assertEquals(listOf(1L, 2L), comparison.baselineOrder)
        assertEquals(listOf(2L, 1L), comparison.candidateOrder)
        assertTrue(comparison.changedPositions > 0)
    }

    @Test
    fun `shadow diagnostics are aggregate and bounded`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        intelligence.compareShadow(
            listOf(
                ShadowTask(LocalTaskKind.PLAYBACK_START, sequence = 10, waitingMillis = 0),
                ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = 11, waitingMillis = 0),
            ),
        )

        val diagnostics = intelligence.shadowDiagnostics()
        assertEquals(1, diagnostics.comparisonCount)
        assertEquals(2, diagnostics.comparedTaskCount)
        assertTrue(diagnostics.changedPositionCount in 0..2)
    }

    @Test
    fun `runtime estimates need three completed observations before reordering`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        repeat(1) {
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_MOVIE, 0, 250, TaskOutcome.SUCCESS),
            )
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_SERIES, 0, 2_500, TaskOutcome.SUCCESS),
            )
        }

        val tasks = listOf(
            ShadowTask(LocalTaskKind.HOME_CATALOG_SERIES, sequence = 1, waitingMillis = 0),
            ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 2, waitingMillis = 0),
        )
        val coldStartComparison = intelligence.compareShadow(tasks)
        assertEquals(listOf(1L, 2L), coldStartComparison.candidateOrder)

        repeat(2) {
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_MOVIE, 0, 250, TaskOutcome.SUCCESS),
            )
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_SERIES, 0, 2_500, TaskOutcome.SUCCESS),
            )
        }

        val trainedComparison = intelligence.compareShadow(tasks)
        assertEquals(listOf(2L, 1L), trainedComparison.candidateOrder)
        assertEquals(3, intelligence.estimate(LocalTaskKind.HOME_CATALOG_MOVIE).durationSampleCount)
    }

    @Test
    fun `subsecond age jitter does not defeat a faster observed task class`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        repeat(3) {
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_MOVIE, 0, 250, TaskOutcome.SUCCESS),
            )
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_SERIES, 0, 2_500, TaskOutcome.SUCCESS),
            )
        }

        val comparison = intelligence.compareShadow(
            listOf(
                ShadowTask(LocalTaskKind.HOME_CATALOG_SERIES, sequence = 1, waitingMillis = 999),
                ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 2, waitingMillis = 0),
            ),
        )

        assertEquals(listOf(2L, 1L), comparison.candidateOrder)
    }

    @Test
    fun `work-based shadow guard bounds later-task overtaking`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        repeat(3) {
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_SERIES, 0, 30_000, TaskOutcome.SUCCESS),
            )
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_MOVIE, 0, 25_000, TaskOutcome.SUCCESS),
            )
        }
        val tasks = listOf(
            ShadowTask(LocalTaskKind.HOME_CATALOG_SERIES, sequence = 0, waitingMillis = 0),
            ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 1, waitingMillis = 0),
            ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 2, waitingMillis = 0),
            ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 3, waitingMillis = 0),
            ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence = 4, waitingMillis = 0),
        )

        val comparison = intelligence.compareShadow(
            tasks = tasks,
            workerCount = 1,
            maxOvertakeWorkMillis = 60_000,
        )
        val diagnostics = intelligence.shadowDiagnostics()

        assertEquals(listOf(1L, 2L, 3L, 4L, 0L), comparison.candidateOrder)
        assertEquals(listOf(1L, 2L, 3L, 0L, 4L), comparison.guardedCandidateOrder)
        assertEquals(1, comparison.guardFireCount)
        assertEquals(1, diagnostics.guardFireCount)
        assertEquals(80_000L, comparison.baselineEstimate.meanFlowTimeMillis)
        assertEquals(76_000L, comparison.candidateEstimate.meanFlowTimeMillis)
        assertEquals(77_000L, comparison.guardedEstimate.meanFlowTimeMillis)
        assertEquals(100_000L, comparison.candidateEstimate.maximumExtraWaitOverFifoMillis)
        assertEquals(75_000L, comparison.guardedEstimate.maximumExtraWaitOverFifoMillis)
        assertEquals(comparison.guardedEstimate, diagnostics.lastGuardedEstimate)
    }

    @Test
    fun `multiworker overtake guard limits oldest task delay relative to fifo`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        repeat(3) {
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_SERIES, 0, 30_000, TaskOutcome.SUCCESS),
            )
            intelligence.record(
                TaskObservation(LocalTaskKind.HOME_CATALOG_MOVIE, 0, 25_000, TaskOutcome.SUCCESS),
            )
        }
        val tasks = buildList {
            add(ShadowTask(LocalTaskKind.HOME_CATALOG_SERIES, sequence = 0, waitingMillis = 0))
            (1L..6L).forEach { sequence ->
                add(ShadowTask(LocalTaskKind.HOME_CATALOG_MOVIE, sequence, waitingMillis = 0))
            }
        }

        val comparison = intelligence.compareShadow(
            tasks = tasks,
            workerCount = 2,
            maxOvertakeWorkMillis = 60_000,
        )

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 0L), comparison.candidateOrder)
        assertEquals(listOf(1L, 2L, 3L, 4L, 0L, 5L, 6L), comparison.guardedCandidateOrder)
        assertEquals(75_000L, comparison.candidateEstimate.maximumExtraWaitOverFifoMillis)
        assertEquals(50_000L, comparison.guardedEstimate.maximumExtraWaitOverFifoMillis)
    }

    @Test
    fun `shadow comparison caps each evaluation window`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val tasks = List(256) { index ->
            ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = index.toLong(), waitingMillis = 0)
        }

        val comparison = intelligence.compareShadow(tasks)
        val diagnostics = intelligence.shadowDiagnostics()

        assertEquals(128, comparison.baselineOrder.size)
        assertEquals(128, comparison.candidateOrder.size)
        assertEquals(128, diagnostics.comparedTaskCount)
        assertEquals(1, diagnostics.comparisonCount)
    }

    @Test
    fun `catalog media classes learn independent execution estimates`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        intelligence.record(
            TaskObservation(LocalTaskKind.HOME_CATALOG_MOVIE, 0, 250, TaskOutcome.SUCCESS),
        )
        intelligence.record(
            TaskObservation(LocalTaskKind.HOME_CATALOG_SERIES, 0, 2_500, TaskOutcome.SUCCESS),
        )

        val movie = intelligence.estimate(LocalTaskKind.HOME_CATALOG_MOVIE)
        val series = intelligence.estimate(LocalTaskKind.HOME_CATALOG_SERIES)

        assertEquals(1, movie.sampleCount)
        assertEquals(1, series.sampleCount)
        assertTrue(movie.executionMillis < series.executionMillis)
    }

    @Test
    fun `concurrent observations are not lost`() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val writers = List(8) {
            async {
                repeat(100) {
                    intelligence.record(
                        TaskObservation(LocalTaskKind.HOME_CATALOG, 5, 50, TaskOutcome.SUCCESS),
                    )
                }
            }
        }
        writers.forEach { it.await() }

        assertEquals(800, intelligence.estimate(LocalTaskKind.HOME_CATALOG).sampleCount)
    }
}

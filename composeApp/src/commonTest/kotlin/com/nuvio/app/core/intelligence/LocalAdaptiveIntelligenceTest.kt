package com.nuvio.app.core.intelligence

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalAdaptiveIntelligenceTest {
    @Test
    fun `cold start uses safe task class defaults`() {
        val intelligence = LocalAdaptiveIntelligence()

        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)

        assertEquals(0, estimate.sampleCount)
        assertEquals(LocalTaskKind.HOME_CATALOG.coldStartMillis, estimate.executionMillis)
        assertEquals(0L, estimate.meanQueueWaitMillis)
    }

    @Test
    fun `observations update bounded duration estimates and aggregate outcomes`() {
        val intelligence = LocalAdaptiveIntelligence()

        intelligence.record(
            TaskObservation(
                kind = LocalTaskKind.HOME_CATALOG,
                queueWaitMillis = 120,
                executionMillis = 1_000,
                outcome = TaskOutcome.SUCCESS,
            ),
        )
        intelligence.record(
            TaskObservation(
                kind = LocalTaskKind.HOME_CATALOG,
                queueWaitMillis = 280,
                executionMillis = 2_000,
                outcome = TaskOutcome.FAILURE,
            ),
        )
        intelligence.record(
            TaskObservation(
                kind = LocalTaskKind.HOME_CATALOG,
                queueWaitMillis = 0,
                executionMillis = 0,
                outcome = TaskOutcome.CANCELLED,
            ),
        )

        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)
        assertEquals(3, estimate.sampleCount)
        assertEquals(1, estimate.failureCount)
        assertEquals(1, estimate.cancellationCount)
        assertTrue(estimate.executionMillis in 1_000L..2_000L)
        assertTrue(estimate.meanQueueWaitMillis in 100L..200L)
    }

    @Test
    fun `extreme observations cannot poison future estimates`() {
        val intelligence = LocalAdaptiveIntelligence()

        intelligence.record(
            TaskObservation(
                kind = LocalTaskKind.DETAIL_OPEN,
                queueWaitMillis = 10,
                executionMillis = 500,
                outcome = TaskOutcome.SUCCESS,
            ),
        )
        intelligence.record(
            TaskObservation(
                kind = LocalTaskKind.DETAIL_OPEN,
                queueWaitMillis = Long.MAX_VALUE,
                executionMillis = Long.MAX_VALUE,
                outcome = TaskOutcome.SUCCESS,
            ),
        )

        val estimate = intelligence.estimate(LocalTaskKind.DETAIL_OPEN)
        assertTrue(estimate.executionMillis <= 2_000L)
        assertTrue(estimate.meanQueueWaitMillis <= 60_000L)
    }

    @Test
    fun `shadow ranking preserves stable order for equivalent tasks`() {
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
    fun `aged background work gains priority over fresh catalogue work`() {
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
    fun `shadow comparison contains only sequence identifiers and aggregate changes`() {
        val intelligence = LocalAdaptiveIntelligence()
        val comparison = intelligence.compareShadow(
            listOf(
                ShadowTask(LocalTaskKind.PLAYBACK_START, sequence = 10, waitingMillis = 0),
                ShadowTask(LocalTaskKind.HOME_CATALOG, sequence = 11, waitingMillis = 0),
            ),
        )

        assertEquals(2, comparison.baselineOrder.size)
        assertEquals(2, comparison.candidateOrder.size)
        assertTrue(comparison.changedPositions in 0..2)
    }
}

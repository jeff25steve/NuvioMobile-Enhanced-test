package com.nuvio.app.features.home

import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligence
import com.nuvio.app.core.intelligence.LocalTaskKind
import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligenceRuntime
import com.nuvio.app.features.search.searchCatalogFetchResults
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeCatalogShadowTest {
    @Test
    fun batchIsReplayedOnceWithMeasuredDurations() = runTest {
        val engine = LocalAdaptiveIntelligence()
        val started = mutableListOf<Long>()
        homeCatalogFetchResults(
            requests = listOf(2_000L, 500L, 100L),
            maxConcurrent = 1,
            intelligence = engine,
            timeSource = testScheduler.timeSource,
        ) { delay(it); started += it }.toList()

        assertEquals(listOf(2_000L, 500L, 100L), started)
        val diagnostics = engine.shadowDiagnostics()
        assertEquals(1, diagnostics.batchCount)
        assertEquals(2_366L, diagnostics.lastReplay?.fifo?.meanFlowMillis)
    }

    @Test
    fun queueWaitIsMeasuredFromBatchStart() = runTest {
        val engine = LocalAdaptiveIntelligence()
        homeCatalogFetchResults(
            requests = listOf(1, 2, 3, 4),
            maxConcurrent = 1,
            intelligence = engine,
            timeSource = testScheduler.timeSource,
        ) { delay(1_000) }.toList()
        // EWMA of 0, 1000, 2000, 3000 with alpha 0.25.
        assertEquals(
            1_265L,
            engine.estimate(LocalTaskKind.HOME_CATALOG_OTHER).meanQueueWaitMillis,
        )
    }

    @Test
    fun selfCancellingFetchFailsWithoutStallingTheQueue() = runTest {
        val results = homeCatalogFetchResults(
            requests = listOf(1, 2, 3, 4),
            maxConcurrent = 1,
            intelligence = LocalAdaptiveIntelligence(),
        ) { if (it == 1) withTimeout(10) { delay(100) }; it }.toList()

        assertEquals(listOf(1, 2, 3, 4), results.map { it.first })
        assertTrue(results.first().second.isFailure)
        assertTrue(results.first().second.exceptionOrNull() is TimeoutCancellationException)
        assertTrue(results.drop(1).all { it.second.isSuccess })
    }

    @Test
    fun directlyCancelledRequestDoesNotRemoveShadowWorker() = runTest {
        val engine = LocalAdaptiveIntelligence()
        val results = withTimeout(1_000) {
            homeCatalogFetchResults(listOf(1, 2, 3), 1, engine) { request ->
                if (request == 1) {
                    currentCoroutineContext().cancel()
                    awaitCancellation()
                }
                request
            }.toList()
        }
        assertTrue(results.first().second.isFailure)
        assertEquals(listOf(2, 3), results.drop(1).map { it.second.getOrThrow() })
    }

    @Test
    fun searchCatalogsDoNotTrainHomeShadowEngine() = runTest {
        val engine = LocalAdaptiveIntelligenceRuntime.instance
        val before = engine.estimate(LocalTaskKind.HOME_CATALOG_OTHER)
        val diagnostics = engine.shadowDiagnostics()
        val results = searchCatalogFetchResults(listOf({ 1 }, { 2 })).toList()
        assertEquals(listOf(1, 2), results.map { it.second.getOrThrow() }.sorted())
        assertEquals(before, engine.estimate(LocalTaskKind.HOME_CATALOG_OTHER))
        assertEquals(diagnostics, engine.shadowDiagnostics())
    }

    @Test
    fun cancelledBatchRecordsCancellationAndIsNotEvaluated() = runTest {
        val engine = LocalAdaptiveIntelligence()
        val started = CompletableDeferred<Unit>()
        val job = launch {
            homeCatalogFetchResults(listOf(1, 2), 1, engine) {
                started.complete(Unit)
                awaitCancellation()
            }.collect { }
        }
        runCurrent()
        started.await()
        job.cancelAndJoin()

        assertEquals(1, engine.estimate(LocalTaskKind.HOME_CATALOG_OTHER).cancellationCount)
        assertEquals(0, engine.shadowDiagnostics().batchCount)
    }

    @Test
    fun classifierFailureDoesNotFailTheFetch() = runTest {
        val engine = LocalAdaptiveIntelligence()
        val results = homeCatalogFetchResults(
            requests = listOf(1),
            maxConcurrent = 1,
            intelligence = engine,
            taskKind = { error("boom") },
        ) { it }.toList()
        assertTrue(results.single().second.isSuccess)
        assertEquals(1, engine.shadowDiagnostics().instrumentationFailureCount)
    }

    @Test
    fun largeBatchCompletesAndReplaysABoundedPrefix() = runTest {
        val engine = LocalAdaptiveIntelligence()
        val results = homeCatalogFetchResults((1..500).toList(), 6, engine) { it }.toList()
        assertEquals(500, results.size)
        assertEquals(128, engine.shadowDiagnostics().taskCount)
    }

    @Test
    fun classificationAndBudget() {
        assertEquals(LocalTaskKind.HOME_CATALOG_MOVIE, homeCatalogTaskKind(" Movie "))
        assertEquals(LocalTaskKind.HOME_CATALOG_OTHER, homeCatalogTaskKind("tv"))
        (1..6).forEach { assertEquals(60_000L, homeCatalogShadowOvertakeBudgetMillis(it)) }
    }

    @Test
    fun successFailureAndCancellationAreRecordedOnTheInjectedIntelligenceInstance() = runTest {
        val intelligence = LocalAdaptiveIntelligence()

        val success = homeCatalogFetchResults(
            requests = listOf("success"),
            maxConcurrent = 1,
            intelligence = intelligence,
        ) { "loaded" }.toList()
        assertTrue(success.single().second.isSuccess)

        val failure = homeCatalogFetchResults(
            requests = listOf("failure"),
            maxConcurrent = 1,
            intelligence = intelligence,
        ) { error("provider unavailable") }.toList()
        assertTrue(failure.single().second.isFailure)

        val started = CompletableDeferred<Unit>()
        val job = launch {
            homeCatalogFetchResults(
                requests = listOf("cancelled"),
                maxConcurrent = 1,
                intelligence = intelligence,
            ) {
                started.complete(Unit)
                awaitCancellation()
            }.collect { }
        }
        runCurrent()
        started.await()
        job.cancelAndJoin()

        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG_OTHER)
        assertEquals(3, estimate.sampleCount)
        assertEquals(1, estimate.durationSampleCount)
        assertEquals(1, estimate.failureCount)
        assertEquals(1, estimate.cancellationCount)
    }

}
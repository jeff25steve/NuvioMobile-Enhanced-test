package com.nuvio.app.features.home

import com.nuvio.app.core.intelligence.LocalAdaptiveIntelligence
import com.nuvio.app.core.intelligence.LocalTaskKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HomeCatalogFetchSchedulerTest {
    @Test
    fun queuedCatalogsOnlyStartWhenEarlierWorkersBecomeAvailable() = runTest {
        val started = mutableListOf<Int>()
        val completed = mutableListOf<Int>()
        val releaseFirstWave = CompletableDeferred<Unit>()

        val collector = backgroundScope.launch {
            homeCatalogFetchResults(
                requests = (1..5).toList(),
                maxConcurrent = 2,
            ) { request ->
                started += request
                if (request <= 2) releaseFirstWave.await()
                request
            }.collect { (request, result) ->
                assertTrue(result.isSuccess)
                completed += request
            }
        }

        runCurrent()
        assertEquals(listOf(1, 2), started)

        releaseFirstWave.complete(Unit)
        runCurrent()

        assertEquals(listOf(1, 2, 3, 4, 5), started)
        assertEquals((1..5).toList(), completed.sorted())
        collector.cancel()
    }

    @Test
    fun oneFailedCatalogDoesNotPreventLaterCatalogsFromCompleting() = runTest {
        val results = mutableListOf<Pair<String, Result<String>>>()

        homeCatalogFetchResults(
            requests = listOf("broken", "healthy"),
            maxConcurrent = 1,
        ) { request ->
            if (request == "broken") error("provider unavailable")
            "loaded"
        }.collect { results += it }

        assertEquals("broken", results[0].first)
        assertTrue(results[0].second.isFailure)
        assertEquals("healthy", results[1].first)
        assertEquals("loaded", results[1].second.getOrNull())
    }

    @Test
    fun fatalFetchErrorsEscapeTheWorkerPoolInsteadOfBecomingCatalogFailures() = runTest {
        val expected = AssertionError("fatal fetch failure")

        val actual = assertFailsWith<AssertionError> {
            homeCatalogFetchResults(
                requests = listOf(1),
                maxConcurrent = 1,
            ) { throw expected }.collect { }
        }

        assertEquals("fatal fetch failure", actual.message)
    }

    @Test
    fun homeSchedulerRecordsAggregateTimingsWithoutChangingResultOrder() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val results = mutableListOf<Int>()

        homeCatalogFetchResults(
            requests = listOf(1, 2, 3),
            maxConcurrent = 1,
            intelligence = intelligence,
        ) { it }.collect { (request, result) ->
            assertTrue(result.isSuccess)
            results += request
        }

        assertEquals(listOf(1, 2, 3), results)
        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)
        assertEquals(3, estimate.sampleCount)
        assertEquals(0, estimate.failureCount)
        assertEquals(0, estimate.cancellationCount)
        assertEquals(3, estimate.durationSampleCount)
    }

    @Test
    fun catalogTaskKindClassifierIsEvaluatedOnlyOncePerRequest() = runTest {
        val classifiedRequests = mutableListOf<Int>()

        homeCatalogFetchResults(
            requests = listOf(1, 2),
            maxConcurrent = 1,
            taskKind = { request ->
                classifiedRequests += request
                LocalTaskKind.HOME_CATALOG_OTHER
            },
        ) { it }.collect { (_, result) ->
            assertTrue(result.isSuccess)
        }

        assertEquals(listOf(1, 2), classifiedRequests)
    }

    @Test
    fun classifierFailureFallsBackWithoutFailingCatalogFetch() = runTest {
        val intelligence = LocalAdaptiveIntelligence()

        homeCatalogFetchResults(
            requests = listOf(1),
            maxConcurrent = 1,
            intelligence = intelligence,
            taskKind = { throw IllegalStateException("classification failed") },
        ) { "loaded-$it" }.collect { (request, result) ->
            assertEquals(1, request)
            assertEquals("loaded-1", result.getOrNull())
            assertTrue(result.isSuccess)
        }

        val fallbackEstimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG_OTHER)
        assertEquals(1, fallbackEstimate.sampleCount)
        assertEquals(1, intelligence.shadowDiagnostics().instrumentationFailureCount)
    }

    @Test
    fun homeCatalogClassificationUsesOnlyCoarseMediaType() {
        assertEquals(LocalTaskKind.HOME_CATALOG_MOVIE, homeCatalogTaskKind(" Movie "))
        assertEquals(LocalTaskKind.HOME_CATALOG_SERIES, homeCatalogTaskKind("series"))
        assertEquals(LocalTaskKind.HOME_CATALOG_OTHER, homeCatalogTaskKind("custom-provider-type"))
    }

    @Test
    fun shadowOvertakeWorkBudgetMatchesTheBoundedHomeFetchModel() {
        (1..6).forEach { workerCount ->
            assertEquals(60_000L, homeCatalogShadowOvertakeBudgetMillis(workerCount))
        }
    }

    @Test
    fun shadowQueueRechecksStayBoundedForLargeHomeBatches() = runTest {
        val intelligence = LocalAdaptiveIntelligence()

        homeCatalogFetchResults(
            requests = (1..128).toList(),
            maxConcurrent = 1,
            intelligence = intelligence,
        ) { it }.collect { (_, result) ->
            assertTrue(result.isSuccess)
        }

        assertTrue(intelligence.shadowDiagnostics().comparisonCount <= 9)
    }

    @Test
    fun failedHomeFetchIsRecordedInTheInjectedIntelligenceInstance() = runTest {
        val intelligence = LocalAdaptiveIntelligence()

        homeCatalogFetchResults(
            requests = listOf(1),
            maxConcurrent = 1,
            intelligence = intelligence,
        ) {
            error("provider unavailable")
        }.collect { (_, result) ->
            assertTrue(result.isFailure)
        }

        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)
        assertEquals(1, estimate.sampleCount)
        assertEquals(1, estimate.failureCount)
        assertEquals(1, estimate.durationSampleCount)
        assertEquals(0, estimate.cancellationCount)
    }

    @Test
    fun homeSchedulerComparesLearnedOrderButStillExecutesTheExistingFifoOrder() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        intelligence.record(
            com.nuvio.app.core.intelligence.TaskObservation(
                LocalTaskKind.HOME_CATALOG_MOVIE,
                queueWaitMillis = 0,
                executionMillis = 250,
                outcome = com.nuvio.app.core.intelligence.TaskOutcome.SUCCESS,
            ),
        )
        intelligence.record(
            com.nuvio.app.core.intelligence.TaskObservation(
                LocalTaskKind.HOME_CATALOG_SERIES,
                queueWaitMillis = 0,
                executionMillis = 2_500,
                outcome = com.nuvio.app.core.intelligence.TaskOutcome.SUCCESS,
            ),
        )
        repeat(2) {
            intelligence.record(
                com.nuvio.app.core.intelligence.TaskObservation(
                    LocalTaskKind.HOME_CATALOG_MOVIE,
                    queueWaitMillis = 0,
                    executionMillis = 250,
                    outcome = com.nuvio.app.core.intelligence.TaskOutcome.SUCCESS,
                ),
            )
            intelligence.record(
                com.nuvio.app.core.intelligence.TaskObservation(
                    LocalTaskKind.HOME_CATALOG_SERIES,
                    queueWaitMillis = 0,
                    executionMillis = 2_500,
                    outcome = com.nuvio.app.core.intelligence.TaskOutcome.SUCCESS,
                ),
            )
        }
        val actualOrder = mutableListOf<String>()

        homeCatalogFetchResults(
            requests = listOf("series", "movie"),
            maxConcurrent = 1,
            intelligence = intelligence,
            taskKind = ::homeCatalogTaskKind,
        ) { request ->
            actualOrder += request
            request
        }.collect { }

        assertEquals(listOf("series", "movie"), actualOrder)
        val diagnostics = intelligence.shadowDiagnostics()
        assertEquals(1, diagnostics.comparisonCount)
        assertEquals(2, diagnostics.comparedTaskCount)
        assertEquals(2, diagnostics.changedPositionCount)
        assertTrue(diagnostics.lastCandidateEstimate.meanFlowTimeMillis <
            diagnostics.lastBaselineEstimate.meanFlowTimeMillis)
        assertEquals(250L, diagnostics.lastCandidateEstimate.maximumExtraWaitOverFifoMillis)
    }

    @Test
    fun shadowDiagnosticFailureDoesNotCancelFifoFetches() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val results = mutableListOf<Int>()

        homeCatalogFetchResults(
            requests = listOf(1, 2),
            maxConcurrent = 1,
            intelligence = intelligence,
            shadowCompare = { _, _, _ -> error("shadow diagnostic failed") },
        ) { it }.collect { (request, result) ->
            assertTrue(result.isSuccess)
            results += request
        }

        assertEquals(listOf(1, 2), results)
        assertEquals(1, intelligence.shadowDiagnostics().instrumentationFailureCount)
    }

    @Test
    fun observationFailureDoesNotTurnSuccessfulFetchIntoFailure() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        var failSuccessfulObservation = true

        homeCatalogFetchResults(
            requests = listOf(1),
            maxConcurrent = 1,
            intelligence = intelligence,
            recordObservation = { observation ->
                if (observation.outcome == com.nuvio.app.core.intelligence.TaskOutcome.SUCCESS &&
                    failSuccessfulObservation
                ) {
                    failSuccessfulObservation = false
                    error("observation write failed")
                }
                intelligence.record(observation)
            },
        ) { "loaded-$it" }.collect { (request, result) ->
            assertEquals(1, request)
            assertEquals("loaded-1", result.getOrNull())
            assertTrue(result.isSuccess)
        }
        assertEquals(1, intelligence.shadowDiagnostics().instrumentationFailureCount)
    }

    @Test
    fun failedObservationDoesNotCancelLaterCatalogs() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val results = mutableListOf<Pair<String, Result<String>>>()

        homeCatalogFetchResults(
            requests = listOf("broken", "healthy"),
            maxConcurrent = 1,
            intelligence = intelligence,
            recordObservation = { observation ->
                if (observation.outcome == com.nuvio.app.core.intelligence.TaskOutcome.FAILURE) {
                    error("failure observation write failed")
                }
                intelligence.record(observation)
            },
        ) { request ->
            if (request == "broken") error("provider unavailable")
            "loaded"
        }.collect { results += it }

        assertEquals(2, results.size)
        assertEquals("broken", results[0].first)
        assertTrue(results[0].second.isFailure)
        assertEquals("healthy", results[1].first)
        assertEquals("loaded", results[1].second.getOrNull())
        assertEquals(1, intelligence.shadowDiagnostics().instrumentationFailureCount)
    }

    @Test
    fun cancelledHomeFetchIsRecordedAsCancellationAndStillPropagates() = runTest {
        val intelligence = LocalAdaptiveIntelligence()
        val started = CompletableDeferred<Unit>()
        val collector = backgroundScope.launch {
            homeCatalogFetchResults(
                requests = listOf(1),
                maxConcurrent = 1,
                intelligence = intelligence,
            ) {
                started.complete(Unit)
                awaitCancellation()
            }.collect { }
        }

        runCurrent()
        started.await()
        collector.cancelAndJoin()

        val estimate = intelligence.estimate(LocalTaskKind.HOME_CATALOG)
        assertEquals(1, estimate.sampleCount)
        assertEquals(1, estimate.cancellationCount)
        assertEquals(0, estimate.durationSampleCount)
        assertEquals(0, estimate.failureCount)
    }
}

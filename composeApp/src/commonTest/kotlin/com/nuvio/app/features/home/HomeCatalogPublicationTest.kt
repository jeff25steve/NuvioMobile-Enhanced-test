package com.nuvio.app.features.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class HomeCatalogPublicationTest {
    @Test
    fun slowThirdProviderCannotHideCompletedCatalogs() = runTest {
        val updates = mutableListOf<Pair<Long, List<Int>>>()
        val rows = mutableListOf<Int>()
        homeCatalogFetchResults(listOf(0L, 80L, 30_000L), maxConcurrent = 3) { latency ->
            delay(latency)
            latency.toInt()
        }.collectHomeCatalogUpdates(
            interval = 200.milliseconds,
            clock = testScheduler.timeSource,
            record = { (_, result) ->
                rows += result.getOrThrow()
                false
            },
            publish = { updates += testScheduler.currentTime to rows.toList() },
        )
        assertEquals(200L to listOf(0, 80), updates[1])
        assertEquals(listOf(0, 80, 30_000), rows)
    }

    @Test
    fun firstUsefulRowAndHeroPublishImmediatelyAndPendingRowsDoNotWaitForStragglers() = runTest {
        val publications = mutableListOf<Pair<Long, Int>>()
        var latest = 0
        flow {
            emit(0) // empty provider
            delay(10)
            emit(1) // first usable row
            delay(20)
            emit(2)
            emit(3)
            delay(400)
            emit(4)
            delay(10)
            emit(5) // hero resolved
            delay(5_000)
        }.collectHomeCatalogUpdates(
            interval = 200.milliseconds,
            clock = testScheduler.timeSource,
            record = { latest = it; it == 1 || it == 5 },
            publish = { publications += testScheduler.currentTime to latest },
        )
        assertEquals(listOf(0L to 0, 10L to 1, 210L to 3, 430L to 4, 440L to 5), publications)
    }

    @Test
    fun completionLeavesFinalFlushToRepositoryAndPreservesEveryResult() = runTest {
        val recorded = mutableListOf<Int>()
        val published = mutableListOf<Int>()
        flow {
            emit(1)
            delay(20)
            emit(2)
            emit(3)
        }.collectHomeCatalogUpdates(
            200.milliseconds, testScheduler.timeSource,
            record = { recorded += it; false },
            publish = { published += recorded.last() },
        )
        assertEquals(listOf(1, 2, 3), recorded)
        assertEquals(listOf(1), published)
        assertEquals(20L, testScheduler.currentTime)
    }

    @Test
    fun cancellationStopsThePendingFlushAndProducer() = runTest {
        var publications = 0
        var stopped = false
        val job = launch {
            flow {
                try {
                    emit(1)
                    emit(2)
                    awaitCancellation()
                } finally {
                    stopped = true
                }
            }.collectHomeCatalogUpdates(
                200.milliseconds, testScheduler.timeSource, { false }, { publications++ },
            )
        }
        runCurrent()
        job.cancelAndJoin()
        advanceTimeBy(500)
        assertEquals(1, publications)
        assertEquals(true, stopped)
    }

    @Test
    fun upstreamFailureIsNotTreatedAsCompletion() = runTest {
        assertFailsWith<IllegalStateException> {
            flow<Int> { error("failed") }.collectHomeCatalogUpdates(
                200.milliseconds, testScheduler.timeSource, { false }, {},
            )
        }
    }
}

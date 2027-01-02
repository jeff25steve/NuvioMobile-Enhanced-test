package com.nuvio.app.features.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class HomeNextUpResultsTest {
    @Test
    fun finalPublicationIsOnlyNeededForUnpublishedOrFailedResults() = runTest {
        var saves = 0
        val publisher = HomeNextUpPublisher { ++saves != 2 }
        // Even a completely transient first batch must publish cached fallbacks.
        publisher.finishBatch()
        assertEquals(1, saves)
        publisher.publishChanges()
        assertEquals(2, saves)
        publisher.finishBatch()
        assertEquals(3, saves)
        repeat(12) { publisher.publishChanges() }
        publisher.finishBatch()
        publisher.finishBatch()
        assertEquals(15, saves)
    }

    @Test
    fun resultAtThePublishDeadlineIsDeliveredExactlyOnce() = runTest {
        val results = Channel<Int>(1)
        launch {
            delay(400)
            results.send(1)
            results.close()
        }
        runCurrent()
        val beforeDeadline = results.receiveNextUpBeforePublish(400.milliseconds)
        assertEquals(1, beforeDeadline ?: results.receive())
        assertTrue(results.receiveCatching().isClosed)
    }

    @Test
    fun publishingBeforeTheNextResultDoesNotCancelTheStream() = runTest {
        val results = Channel<Int>(1)
        assertEquals(null, results.receiveNextUpBeforePublish(400.milliseconds))
        results.send(2)
        assertEquals(2, results.receiveNextUpBeforePublish(0.milliseconds))
        results.close()
    }

    @Test
    fun slowConsumerBoundsQueuedWorkAndStillReceivesEveryCandidate() = runTest {
        var reads = 0
        val candidates = object : AbstractList<Int>() {
            override val size = 1_000
            override fun get(index: Int): Int {
                reads++
                return index
            }
        }
        val results = homeNextUpResults(candidates, 4) { it }
        runCurrent()
        assertTrue(reads in 1..8, "read $reads candidates before the first receive")
        val delivered = List(candidates.size) { results.receive() }
        assertEquals(candidates.indices.toList(), delivered.sorted())
    }

    @Test
    fun freeWorkersContinuePastASlowFirstCandidate() = runTest {
        val gate = CompletableDeferred<Unit>()
        val results = homeNextUpResults(listOf(1, 2, 3), 2) {
            if (it == 1) gate.await()
            it
        }
        assertEquals(2, results.receive())
        assertEquals(3, results.receive())
        gate.complete(Unit)
        assertEquals(1, results.receive())
    }

    @Test
    fun cancellationReleasesWorkersWithoutStartingQueuedTitles() = runTest {
        var started = 0
        var finished = 0
        val job = launch {
            homeNextUpResults((1..100).toList(), 4) {
                started++
                try {
                    awaitCancellation()
                } finally {
                    finished++
                }
            }.receive()
        }
        runCurrent()
        assertEquals(4, started)
        job.cancelAndJoin()
        assertEquals(4, finished)
        assertEquals(4, started)
    }

    @Test
    fun cancelledLookupDoesNotStrandReceiverWaitingForAMissingResult() = runTest {
        val results = homeNextUpResults(listOf(1), 1) { throw CancellationException("cancelled lookup") }
        assertFailsWith<CancellationException> { results.receive() }
    }
}

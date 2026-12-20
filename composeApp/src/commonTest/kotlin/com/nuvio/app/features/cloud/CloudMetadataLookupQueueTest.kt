package com.nuvio.app.features.cloud

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CloudMetadataLookupQueueTest {
    @Test
    fun emitsFastMetadataBeforeAnEarlierSlowLookupFinishes() = runTest {
        val releaseFirstLookup = CompletableDeferred<Unit>()
        val emitted = mutableListOf<Int>()

        val collection = launch {
            cloudMetadataLookupResults(
                items = listOf(1, 2, 3),
                maxConcurrent = 2,
            ) { item ->
                if (item == 1) releaseFirstLookup.await()
                item
            }.collect { (item, _) ->
                emitted += item
            }
        }

        runCurrent()
        assertEquals(listOf(2, 3), emitted)

        releaseFirstLookup.complete(Unit)
        collection.join()
        assertEquals(listOf(2, 3, 1), emitted)
    }

    @Test
    fun neverRunsMoreLookupsAtOnceThanTheConfiguredWorkerCount() = runTest {
        var activeLookups = 0
        var peakLookups = 0

        val results = cloudMetadataLookupResults(
            items = (1..15).toList(),
            maxConcurrent = 3,
        ) { item ->
            activeLookups += 1
            peakLookups = maxOf(peakLookups, activeLookups)
            delay(10)
            activeLookups -= 1
            item * 10
        }.toList()

        assertEquals(3, peakLookups)
        assertEquals((1..15).toSet(), results.map { it.first }.toSet())
        assertEquals((1..15).map { it * 10 }.toSet(), results.mapNotNull { it.second }.toSet())
    }

    @Test
    fun overlappingRequestBatchesShareTheSameGlobalLookupBudget() = runTest {
        val permits = Semaphore(3)
        var activeLookups = 0
        var peakLookups = 0

        suspend fun lookup(item: Int): Int = permits.withPermit {
            activeLookups += 1
            peakLookups = maxOf(peakLookups, activeLookups)
            delay(10)
            activeLookups -= 1
            item
        }

        val results = coroutineScope {
            val firstRequest = async {
                cloudMetadataLookupResults((1..10).toList(), maxConcurrent = 4, fetch = ::lookup).toList()
            }
            val secondRequest = async {
                cloudMetadataLookupResults((11..20).toList(), maxConcurrent = 4, fetch = ::lookup).toList()
            }
            firstRequest.await() + secondRequest.await()
        }

        assertEquals(3, peakLookups)
        assertEquals(20, results.size)
    }

    @Test
    fun oneProviderFailureDoesNotStopOtherQueuedMetadataLookups() = runTest {
        val results = cloudMetadataLookupResults(
            items = listOf(1, 2, 3),
            maxConcurrent = 2,
        ) { item ->
            if (item == 2) error("temporary TMDB failure")
            item * 10
        }.toList()

        assertEquals(
            mapOf(1 to 10, 2 to null, 3 to 30),
            results.associate { it.first to it.second },
        )
    }

    @Test
    fun cancellationReachesAnInProgressLookup() = runTest {
        val lookupStarted = CompletableDeferred<Unit>()
        val lookupCancelled = CompletableDeferred<Unit>()

        val collection = launch {
            cloudMetadataLookupResults(
                items = listOf(1, 2, 3),
                maxConcurrent = 1,
            ) {
                lookupStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    lookupCancelled.complete(Unit)
                }
            }.collect { }
        }

        runCurrent()
        assertTrue(lookupStarted.isCompleted)

        collection.cancelAndJoin()
        assertTrue(lookupCancelled.isCompleted)
    }

    @Test
    fun rejectsAZeroWorkerLimit() = runTest {
        var rejected = false
        try {
            cloudMetadataLookupResults(
                items = listOf(1),
                maxConcurrent = 0,
            ) { it }.collect { }
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }
}

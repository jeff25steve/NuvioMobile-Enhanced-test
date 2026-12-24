package com.nuvio.app.features.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryMetadataResultsTest {
    @Test
    fun fasterVisiblePosterPublishesWithoutWaitingForSlowSibling() = runTest {
        val finishSlow = CompletableDeferred<Unit>()
        val collected = mutableListOf<String>()
        val visibleItems = MutableStateFlow(listOf("slow", "fast"))

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 2,
            ) { item ->
                if (item == "slow") {
                    finishSlow.await()
                    "slow-release"
                } else {
                    "fast-release"
                }
            }.collect { (_, result) -> collected += result }
        }

        runCurrent()

        assertEquals(listOf("fast-release"), collected)
        assertTrue(collector.isActive, "The slow sibling should still be running")

        finishSlow.complete(Unit)
        runCurrent()

        assertEquals(listOf("fast-release", "slow-release"), collected)
        collector.cancel()
        runCurrent()
    }

    @Test
    fun visibleMetadataFetchesNeverExceedConfiguredConcurrency() = runTest {
        var activeFetches = 0
        var maxActiveFetches = 0
        val collected = mutableListOf<Int>()
        val visibleItems = MutableStateFlow((1..12).toList())

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 3,
            ) { item ->
                activeFetches += 1
                maxActiveFetches = maxOf(maxActiveFetches, activeFetches)
                yield()
                activeFetches -= 1
                item
            }.collect { (_, result) -> collected += result }
        }

        runCurrent()

        assertEquals((1..12).toList(), collected.sorted())
        assertEquals(3, maxActiveFetches)
        collector.cancel()
        runCurrent()
    }


    @Test
    fun duplicateVisibleKeysShareOneMetadataRequest() = runTest {
        val visibleItems = MutableStateFlow(listOf("same", "same"))
        var attempts = 0
        val results = mutableListOf<String>()

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 2,
            ) { item ->
                attempts += 1
                "$item-release"
            }.collect { (_, result) -> results += result }
        }

        runCurrent()

        assertEquals(1, attempts)
        assertEquals(listOf("same-release"), results)
        collector.cancel()
        runCurrent()
    }

    @Test
    fun leavingViewportCancelsOnlyStaleJobsAndNewItemsDoNotWaitForOldBatch() = runTest {
        val visibleItems = MutableStateFlow(listOf("offscreen", "retained"))
        val offscreenCancelled = CompletableDeferred<Unit>()
        val retainedStarted = CompletableDeferred<Unit>()
        val finishRetained = CompletableDeferred<Unit>()
        val newStarted = CompletableDeferred<Unit>()
        var retainedFetchCount = 0
        val collected = mutableListOf<String>()

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 2,
            ) { item ->
                when (item) {
                    "offscreen" -> try {
                        awaitCancellation()
                    } finally {
                        offscreenCancelled.complete(Unit)
                    }
                    "retained" -> {
                        retainedFetchCount += 1
                        retainedStarted.complete(Unit)
                        finishRetained.await()
                        "retained-release"
                    }
                    else -> {
                        newStarted.complete(Unit)
                        "new-release"
                    }
                }
            }.collect { (_, result) -> collected += result }
        }

        runCurrent()
        assertTrue(retainedStarted.isCompleted)

        visibleItems.value = listOf("retained", "new")
        runCurrent()

        assertTrue(offscreenCancelled.isCompleted, "Offscreen work should be cancelled")
        assertTrue(newStarted.isCompleted, "Newly visible work should start as soon as a permit frees")
        assertEquals(1, retainedFetchCount, "Work for an item that remains visible must be retained")
        assertEquals(listOf("new-release"), collected)

        finishRetained.complete(Unit)
        runCurrent()

        assertEquals(listOf("new-release", "retained-release"), collected)
        collector.cancel()
        runCurrent()
    }


    @Test
    fun queuedOffscreenRequestIsRemovedBeforeTheNextVisibleItemUsesThePermit() = runTest {
        val visibleItems = MutableStateFlow(listOf("busy", "queued"))
        val busyStarted = CompletableDeferred<Unit>()
        val finishBusy = CompletableDeferred<Unit>()
        val newStarted = CompletableDeferred<Unit>()
        var queuedAttempts = 0

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 1,
            ) { item ->
                when (item) {
                    "busy" -> {
                        busyStarted.complete(Unit)
                        finishBusy.await()
                        "busy-release"
                    }
                    "queued" -> {
                        queuedAttempts += 1
                        "queued-release"
                    }
                    else -> {
                        newStarted.complete(Unit)
                        "new-release"
                    }
                }
            }.collect { }
        }

        runCurrent()
        assertTrue(busyStarted.isCompleted)

        visibleItems.value = listOf("busy", "new")
        runCurrent()
        finishBusy.complete(Unit)
        runCurrent()

        assertTrue(newStarted.isCompleted)
        assertEquals(0, queuedAttempts, "A removed waiter must not start after a permit is released")
        collector.cancel()
        runCurrent()
    }

    @Test
    fun failedItemsAreNotRetriedUntilTheyLeaveAndReenterViewport() = runTest {
        val visibleItems = MutableStateFlow(listOf("retry"))
        var retryAttempts = 0

        val collector = backgroundScope.launch {
            libraryMetadataResults<String, String, String>(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 1,
            ) { item ->
                if (item == "retry") retryAttempts += 1
                null
            }.collect { }
        }

        runCurrent()
        assertEquals(1, retryAttempts)

        visibleItems.value = listOf("retry", "sibling")
        runCurrent()
        assertEquals(1, retryAttempts, "A failed visible item must not spin on each viewport update")

        visibleItems.value = emptyList()
        runCurrent()
        visibleItems.value = listOf("retry")
        runCurrent()

        assertEquals(2, retryAttempts, "Leaving and re-entering the viewport permits one retry")
        collector.cancel()
        runCurrent()
    }

    @Test
    fun cancelledViewportRequestCannotPublishObsoleteResult() = runTest {
        val visibleItems = MutableStateFlow(listOf("same"))
        val collected = mutableListOf<String>()
        var attempts = 0

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 1,
            ) {
                if (++attempts == 1) {
                    // A provider adapter may return a fallback while unwinding cancellation.
                    try {
                        awaitCancellation()
                    } catch (_: kotlinx.coroutines.CancellationException) {
                        "obsolete"
                    }
                } else {
                    "fresh"
                }
            }.collect { (_, result) -> collected += result }
        }

        runCurrent()
        visibleItems.value = emptyList()
        runCurrent()
        assertTrue(collected.isEmpty(), "A cancelled request cannot hydrate the removed poster")
        visibleItems.value = listOf("same")
        runCurrent()
        assertEquals(listOf("fresh"), collected)
        collector.cancel()
        runCurrent()
    }

    @Test
    fun lateCompletionAfterReentryCannotReplaceFreshMetadata() = runTest {
        val visibleItems = MutableStateFlow(listOf("same"))
        val collected = mutableListOf<String>()
        var attempts = 0
        var lateCallback: kotlin.coroutines.Continuation<String>? = null

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 2,
            ) {
                if (++attempts == 1) {
                    // Simulate an adapter whose callback cannot be cancelled.
                    kotlin.coroutines.suspendCoroutine { lateCallback = it }
                } else {
                    "fresh"
                }
            }.collect { (_, result) -> collected += result }
        }

        runCurrent()
        val callback = checkNotNull(lateCallback)
        visibleItems.value = emptyList()
        runCurrent()
        visibleItems.value = listOf("same")
        runCurrent()
        val beforeLateCompletion = collected.toList()
        // Always release the simulated non-cancellable callback before asserting.
        callback.resumeWith(Result.success("obsolete"))
        runCurrent()
        assertEquals(listOf("fresh"), beforeLateCompletion)
        assertEquals(listOf("fresh"), collected)
        collector.cancel()
        runCurrent()
    }

    @Test
    fun cancellingTheViewportCollectorCancelsAllOwnedMetadataJobs() = runTest {
        val visibleItems = MutableStateFlow(listOf("one", "two"))
        val cancelled = mutableSetOf<String>()

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = visibleItems,
                keyOf = { it },
                maxConcurrent = 2,
            ) { item ->
                try {
                    awaitCancellation()
                } finally {
                    cancelled += item
                }
            }.collect { }
        }

        runCurrent()
        collector.cancel()
        runCurrent()

        assertEquals(setOf("one", "two"), cancelled)
    }
}

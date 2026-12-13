package com.nuvio.app.features.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryMetadataResultsTest {
    @Test
    fun fasterVisiblePosterPublishesWithoutWaitingForSlowSibling() = runTest {
        val slowStarted = CompletableDeferred<Unit>()
        val finishSlow = CompletableDeferred<Unit>()
        val collected = mutableListOf<String>()

        val collector = backgroundScope.launch {
            libraryMetadataResults(
                items = listOf("slow", "fast"),
                maxConcurrent = 2,
            ) { item ->
                if (item == "slow") {
                    slowStarted.complete(Unit)
                    finishSlow.await()
                    "slow-release"
                } else {
                    slowStarted.await()
                    "fast-release"
                }
            }.collect { collected += it }
        }

        runCurrent()

        assertEquals(listOf("fast-release"), collected)
        assertTrue(collector.isActive, "The slow sibling should still be running")

        finishSlow.complete(Unit)
        runCurrent()

        assertEquals(listOf("fast-release", "slow-release"), collected)
        collector.cancel()
    }

    @Test
    fun visibleMetadataFetchesNeverExceedConfiguredConcurrency() = runTest {
        var activeFetches = 0
        var maxActiveFetches = 0
        val collected = mutableListOf<Int>()

        libraryMetadataResults(
            items = (1..12).toList(),
            maxConcurrent = 3,
        ) { item ->
            activeFetches += 1
            maxActiveFetches = maxOf(maxActiveFetches, activeFetches)
            yield()
            activeFetches -= 1
            item
        }.collect { collected += it }

        assertEquals((1..12).toList(), collected.sorted())
        assertEquals(3, maxActiveFetches)
    }
}

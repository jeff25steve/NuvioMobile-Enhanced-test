package com.nuvio.app.features.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryReleaseCalendarProgressTest {
    @Test
    fun fastSeriesPublishesBeforeSlowSiblingCompletes() = runTest {
        val finishSlow = CompletableDeferred<String>()
        val completed = mutableListOf<String>()

        val collector = backgroundScope.launch {
            libraryCalendarSeriesFetchResults(
                items = listOf("slow", "fast"),
                maxConcurrent = 2,
            ) { series ->
                if (series == "slow") finishSlow.await() else "fast details"
            }.collect { (series, result) ->
                if (result.isSuccess) completed += series
            }
        }

        runCurrent()

        assertEquals(listOf("fast"), completed)
        assertFalse(finishSlow.isCompleted, "The fast result must arrive while its sibling is still pending")

        finishSlow.complete("slow details")
        runCurrent()

        assertEquals(setOf("slow", "fast"), completed.toSet())
        collector.cancel()
        runCurrent()
    }

    @Test
    fun seriesFetchesStayWithinConfiguredConcurrency() = runTest {
        val maxConcurrent = 4
        val started = mutableSetOf<Int>()
        val completed = mutableSetOf<Int>()
        val finish = List(8) { CompletableDeferred<Unit>() }
        var active = 0
        var maxActive = 0

        val collector = backgroundScope.launch {
            libraryCalendarSeriesFetchResults(
                items = (0 until 8).toList(),
                maxConcurrent = maxConcurrent,
            ) { series ->
                active += 1
                maxActive = maxOf(maxActive, active)
                started += series
                try {
                    finish[series].await()
                    series
                } finally {
                    active -= 1
                }
            }.collect { (series, result) ->
                assertTrue(result.isSuccess)
                completed += series
            }
        }

        runCurrent()

        assertEquals(maxConcurrent, started.size)
        assertEquals(maxConcurrent, maxActive)

        finish.first().complete(Unit)
        runCurrent()

        assertEquals(maxConcurrent + 1, started.size)
        assertTrue(maxActive <= maxConcurrent)

        finish.drop(1).forEach { it.complete(Unit) }
        runCurrent()
        collector.join()

        assertEquals((0 until 8).toSet(), completed)
        assertEquals(0, active)
        collector.cancel()
    }

    @Test
    fun oneSeriesFailureDoesNotBlockHealthySeries() = runTest {
        val results = mutableMapOf<String, Result<String>>()

        libraryCalendarSeriesFetchResults(
            items = listOf("broken", "healthy"),
            maxConcurrent = 1,
        ) { series ->
            if (series == "broken") error("metadata unavailable")
            "healthy details"
        }.collect { (series, result) ->
            results[series] = result
        }

        assertTrue(results.getValue("broken").isFailure)
        assertEquals("healthy details", results.getValue("healthy").getOrThrow())
    }

    @Test
    fun cancellingCalendarCollectorCancelsActiveSeriesFetches() = runTest {
        val started = mutableSetOf<String>()
        val cancelled = mutableSetOf<String>()

        val collector = backgroundScope.launch {
            libraryCalendarSeriesFetchResults(
                items = listOf("one", "two", "queued"),
                maxConcurrent = 2,
            ) { series ->
                started += series
                try {
                    awaitCancellation()
                } finally {
                    cancelled += series
                }
            }.collect { }
        }

        runCurrent()
        assertEquals(setOf("one", "two"), started)

        collector.cancel()
        runCurrent()

        assertEquals(started, cancelled)
        assertEquals(2, cancelled.size)
    }
}

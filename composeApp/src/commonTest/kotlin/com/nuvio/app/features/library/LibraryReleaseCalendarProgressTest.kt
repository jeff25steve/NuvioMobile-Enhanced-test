package com.nuvio.app.features.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryReleaseCalendarProgressTest {
    @Test
    fun providerTimeoutDoesNotStrandQueuedSeries() = runTest {
        val completed = mutableListOf<Int>()
        withTimeout(1_000) {
            libraryCalendarSeriesFetchResults(
                items = listOf(1, 2, 3, 4),
                maxConcurrent = 1,
            ) { series ->
                if (series == 1) withTimeout(10) { awaitCancellation() }
                series
            }.collect { (series, result) ->
                if (series == 1) assertTrue(result.isFailure)
                else assertEquals(series, result.getOrThrow())
                completed += series
            }
        }
        assertEquals(listOf(1, 2, 3, 4), completed)
    }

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
    @Test
    fun episodeSuppressesFallbackOnlyForItsOwnSeriesAndMonth() {
        val seriesA = calendarTestLibraryItem("series-a")
        val seriesB = calendarTestLibraryItem("series-b")
        val current = listOf(
            calendarTestEvent(seriesA, "episode:old-march", "2026-03-02"),
            calendarTestEvent(seriesA, "item:series-a-march", "2026-03-01"),
            calendarTestEvent(seriesA, "item:series-a-april", "2026-04-01"),
            calendarTestEvent(seriesB, "item:series-b-march", "2026-03-01"),
            calendarTestEvent(seriesB, "item:series-b-april", "2026-04-01"),
        )
        val targetMonths = setOf("2026-03", "2026-04")
        val freshMarchEpisode = calendarTestEvent(seriesA, "episode:new-march", "2026-03-06")

        val merged = mergeLibraryCalendarSeriesProgress(
            currentEvents = current,
            progress = LibraryCalendarSeriesProgress(item = seriesA, events = listOf(freshMarchEpisode)),
            targetMonthKeys = targetMonths,
        )

        assertEquals(
            setOf(
                "episode:new-march",
                "item:series-a-april",
                "item:series-b-march",
                "item:series-b-april",
            ),
            merged.map { it.key }.toSet(),
        )

        val finalized = listOf(
            freshMarchEpisode,
            calendarTestEvent(seriesA, "item:series-a-april", "2026-04-01"),
        ).withoutSupersededFallbacks(targetMonths)
        assertEquals(
            setOf("episode:new-march", "item:series-a-april"),
            finalized.map { it.key }.toSet(),
        )
    }

    @Test
    fun failedSeriesKeepsPreviousCalendarEvents() {
        val series = calendarTestLibraryItem("series-a")
        val previous = listOf(
            calendarTestEvent(series, "episode:old-march", "2026-03-02"),
            calendarTestEvent(series, "item:series-a", "2026-03-01"),
        )

        val merged = mergeLibraryCalendarSeriesProgress(
            currentEvents = previous,
            progress = LibraryCalendarSeriesProgress(item = series, events = null),
            targetMonthKeys = setOf("2026-03"),
        )

        assertEquals(previous, merged)
    }

    @Test
    fun successfulSeriesReplacesOnlyItsTargetMonthAndPreservesOtherSeries() {
        val series = calendarTestLibraryItem("series-a")
        val otherSeries = calendarTestLibraryItem("series-b")
        val previous = listOf(
            calendarTestEvent(series, "episode:old-march", "2026-03-02"),
            calendarTestEvent(series, "episode:old-april", "2026-04-02"),
            calendarTestEvent(otherSeries, "episode:other-march", "2026-03-03"),
            calendarTestEvent(series, "item:series-a", "2026-03-01"),
            calendarTestEvent(otherSeries, "item:series-b", "2026-03-01"),
        )
        val fresh = listOf(calendarTestEvent(series, "episode:new-march", "2026-03-06"))

        val merged = mergeLibraryCalendarSeriesProgress(
            currentEvents = previous,
            progress = LibraryCalendarSeriesProgress(item = series, events = fresh),
            targetMonthKeys = setOf("2026-03"),
        )

        assertEquals(
            setOf(
                "episode:old-april",
                "episode:other-march",
                "item:series-b",
                "episode:new-march",
            ),
            merged.map { it.key }.toSet(),
        )
        assertFalse(merged.any { it.key == "episode:old-march" })
        assertFalse(merged.any { it.key == "item:series-a" })
    }

    @Test
    fun successfulEmptySeriesRemovesStaleEpisodesButKeepsItsFallback() {
        val series = calendarTestLibraryItem("series-a")
        val previous = listOf(
            calendarTestEvent(series, "episode:old-march", "2026-03-02"),
            calendarTestEvent(series, "episode:old-april", "2026-04-02"),
            calendarTestEvent(series, "item:series-a", "2026-03-01"),
        )

        val merged = mergeLibraryCalendarSeriesProgress(
            currentEvents = previous,
            progress = LibraryCalendarSeriesProgress(item = series, events = emptyList()),
            targetMonthKeys = setOf("2026-03"),
        )

        assertEquals(setOf("episode:old-april", "item:series-a"), merged.map { it.key }.toSet())
    }

    @Test
    fun episodeOutsideTargetMonthDoesNotSuppressFallbackInsideTargetMonth() {
        val series = calendarTestLibraryItem("series-a")
        val previous = listOf(
            calendarTestEvent(series, "episode:old-april", "2026-04-02"),
            calendarTestEvent(series, "item:series-a", "2026-03-01"),
        )

        val merged = mergeLibraryCalendarSeriesProgress(
            currentEvents = previous,
            progress = LibraryCalendarSeriesProgress(item = series, events = emptyList()),
            targetMonthKeys = setOf("2026-03"),
        )

        assertEquals(setOf("episode:old-april", "item:series-a"), merged.map { it.key }.toSet())
    }

    @Test
    fun retryFinalizationRetainsPreviouslyLoadedMonthsOutsideWarmWindow() {
        val recovered = calendarTestLibraryItem("recovered")
        val failed = calendarTestLibraryItem("failed")
        val unaffected = calendarTestLibraryItem("unaffected")
        val priorOutside = calendarTestEvent(recovered, "episode:old-january", "2026-01-03")
        val priorInside = calendarTestEvent(recovered, "episode:old-march", "2026-03-03")
        val failedInside = calendarTestEvent(failed, "episode:failed-march", "2026-03-04")
        val unaffectedInside = calendarTestEvent(unaffected, "episode:unaffected-march", "2026-03-05")
        val freshInside = calendarTestEvent(recovered, "episode:new-march", "2026-03-06")
        val fallbackInside = calendarTestEvent(recovered, "item:recovered-march", "2026-03-01")

        val finalEvents = mergeLibraryCalendarRetryResults(
            previousEvents = listOf(priorOutside, priorInside, failedInside, unaffectedInside, fallbackInside),
            refreshedEvents = listOf(freshInside),
            recoveredSeriesKeys = setOf(recovered.librarySeriesKey()),
            targetMonthKeys = setOf("2026-03"),
        )

        assertEquals(listOf(priorOutside, failedInside, unaffectedInside, freshInside), finalEvents)
    }

    @Test
    fun retryFinalizationClearsOnlyRefreshedMonthAfterSuccessfulEmptyLookup() {
        val recovered = calendarTestLibraryItem("recovered")
        val outside = calendarTestEvent(recovered, "episode:old-january", "2026-01-03")
        val stale = calendarTestEvent(recovered, "episode:old-march", "2026-03-03")
        val fallback = calendarTestEvent(recovered, "item:recovered-march", "2026-03-01")
        val finalEvents = mergeLibraryCalendarRetryResults(
            previousEvents = listOf(outside, stale, fallback),
            refreshedEvents = emptyList(),
            recoveredSeriesKeys = setOf(recovered.librarySeriesKey()),
            targetMonthKeys = setOf("2026-03"),
        )
        assertEquals(listOf(outside, fallback), finalEvents)
    }

    private fun calendarTestLibraryItem(id: String): LibraryItem = LibraryItem(
        id = id,
        type = "series",
        name = "Series $id",
        savedAtEpochMs = 0L,
    )

    private fun calendarTestEvent(
        item: LibraryItem,
        key: String,
        dateIso: String,
    ): LibraryCalendarEvent {
        val date = requireNotNull(parseLibraryCalendarDate(dateIso))
        return LibraryCalendarEvent(
            key = key,
            date = date,
            rawReleaseInfo = dateIso,
            item = item,
            title = item.name,
            sortTitle = item.name,
        )
    }

}

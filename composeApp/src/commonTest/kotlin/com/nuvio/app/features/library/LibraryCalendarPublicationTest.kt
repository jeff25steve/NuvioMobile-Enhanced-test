package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LibraryCalendarPublicationTest {
    private val months = setOf("2026-03")
    private val series = LibraryItem("tt001", "series", "Series", savedAtEpochMs = 1L)
    private val episode = LibraryCalendarEvent(
        key = "episode:tt001:1:1",
        date = LibraryCalendarDate(2026, 3, 10),
        rawReleaseInfo = "2026-03-10",
        item = series,
        title = "Episode",
    )
    private val snapshot = LibraryReleaseCalendarCacheState(
        cacheKey = "current",
        events = listOf(episode),
        isWarming = true,
        loadedMonthKeys = months,
    )

    @Test
    fun noChangeDoesNotResolveTheEntireLibraryAgain() {
        var resolutions = 0
        repeat(150) { index ->
            val progress = when (index % 3) {
                0 -> LibraryCalendarSeriesProgress(series, null)
                1 -> LibraryCalendarSeriesProgress(series.copy(id = "other-$index"), emptyList())
                else -> LibraryCalendarSeriesProgress(series, listOf(episode.copy()))
            }
            val next = snapshot.withSeriesProgress(progress, months) {
                resolutions++
                true
            }
            assertEquals(snapshot, next)
        }
        assertEquals(0, resolutions)
    }

    @Test
    fun changedResultsRequireLiveOwnershipIncludingSuccessfulEmptyRemoval() {
        for (events in listOf(emptyList(), listOf(episode.copy(title = "Updated")))) {
            val progress = LibraryCalendarSeriesProgress(series, events)
            var resolutions = 0
            val stale = snapshot.withSeriesProgress(progress, months) {
                resolutions++
                false
            }
            assertSame(snapshot, stale)
            val accepted = snapshot.withSeriesProgress(progress, months) {
                resolutions++
                true
            }
            assertEquals(snapshot.copy(events = events), accepted)
            assertEquals(2, resolutions)
        }
    }

    @Test
    fun emptyResultsStillCanonicalizeRestoredEventsBeforeComparison() {
        val earlier = episode.copy(key = "episode:earlier", date = LibraryCalendarDate(2026, 3, 1))
        val restored = snapshot.copy(events = listOf(episode, earlier, episode))
        val progress = LibraryCalendarSeriesProgress(series.copy(id = "other"), emptyList())
        assertEquals(snapshot.copy(events = listOf(earlier, episode)), restored.withSeriesProgress(progress, months) { true })
    }
}

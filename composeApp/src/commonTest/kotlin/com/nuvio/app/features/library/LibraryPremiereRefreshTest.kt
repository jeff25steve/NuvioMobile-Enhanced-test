package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryPremiereRefreshTest {
    @Test
    fun failedRefreshKeepsPremiereWhileHealthyRefreshReplacesIt() {
        val failed = event("failed", 1)
        val healthy = event("healthy", 2)
        val refreshed = event("healthy", 3)
        val empty = event("empty", 4)
        val unchanged = event("unchanged", 5)
        val removed = event("removed", 6)
        val previous = LibraryReleaseCalendarPremiereState(
            events = listOf(failed, healthy, empty, unchanged, removed),
            seriesWithEpisodes = setOf("series:failed", "series:healthy", "series:empty", "series:unchanged", "series:removed"),
            failedSeriesKeys = setOf("series:healthy", "series:removed"),
        )
        val candidates = setOf("series:failed", "series:healthy", "series:empty", "series:unchanged")

        val result = previous.mergeRefresh(
            dueKeys = setOf("series:failed", "series:healthy", "series:empty"),
            freshEvents = listOf(refreshed),
            failedKeys = setOf("series:failed"),
            candidateIds = candidates,
        )

        assertEquals(listOf(failed, refreshed, unchanged), result.events)
        assertEquals(setOf("series:failed", "series:healthy", "series:unchanged"), result.seriesWithEpisodes)
        assertEquals(setOf("series:failed"), result.failedSeriesKeys)
        assertEquals(candidates, result.candidateIds)
    }

    @Test
    fun successWithoutEpisodesClearsPreviouslyFailedPremiere() {
        val failed = event("failed", 1)
        val previous = LibraryReleaseCalendarPremiereState(
            events = listOf(failed),
            seriesWithEpisodes = setOf("series:failed"),
        )
        val keys = setOf("series:failed")
        val firstFailure = previous.mergeRefresh(keys, emptyList(), keys, keys)
        val secondFailure = firstFailure.mergeRefresh(keys, emptyList(), keys, keys)

        assertEquals(listOf(failed), secondFailure.events)
        assertEquals(keys, secondFailure.seriesWithEpisodes)
        val recovered = secondFailure.mergeRefresh(keys, emptyList(), emptySet(), keys)
        assertTrue(recovered.events.isEmpty())
        assertTrue(recovered.seriesWithEpisodes.isEmpty())
        assertTrue(recovered.failedSeriesKeys.isEmpty())
    }

    @Test
    fun failedFirstLookupDoesNotInventPremieres() {
        val keys = setOf("series:new")
        val result = LibraryReleaseCalendarPremiereState().mergeRefresh(keys, emptyList(), keys, keys)
        assertTrue(result.events.isEmpty())
        assertTrue(result.seriesWithEpisodes.isEmpty())
        assertEquals(keys, result.failedSeriesKeys)
    }

    private fun event(id: String, day: Int): LibraryCalendarEvent {
        val item = LibraryItem(id = id, type = "series", name = id, savedAtEpochMs = 0L)
        val date = LibraryCalendarDate(2026, 12, day)
        return LibraryCalendarEvent(
            key = "episode:series:$id:1:1:${date.iso}",
            date = date,
            rawReleaseInfo = date.iso,
            item = item,
            title = id,
            seasonNumber = 1,
            episodeNumber = 1,
            episodeVideoId = "$id:1:1",
        )
    }
}

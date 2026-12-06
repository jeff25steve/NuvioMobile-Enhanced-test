package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryReleaseCalendarStatusTest {
    @Test
    fun `only first episode of first season is a premiere`() {
        assertEquals(LibraryCalendarEventStatus.PREMIERE, eventStatus(season = 1, episode = 1))
        assertEquals(LibraryCalendarEventStatus.NEW_SEASON, eventStatus(season = 2, episode = 1))
        assertEquals(LibraryCalendarEventStatus.STANDARD, eventStatus(season = 2, episode = 2))
    }

    @Test
    fun `episode one with missing season is not incorrectly called a premiere`() {
        assertEquals(LibraryCalendarEventStatus.STANDARD, eventStatus(season = null, episode = 1))
    }

    private fun eventStatus(season: Int?, episode: Int?): LibraryCalendarEventStatus =
        libraryCalendarEventStatus(
            event = LibraryCalendarEvent(
                key = "test",
                date = LibraryCalendarDate(2026, 12, 6),
                rawReleaseInfo = "2026-12-06",
                item = LibraryItem(id = "show", type = "series", name = "Show", savedAtEpochMs = 0L),
                title = "Show",
                seasonNumber = season,
                episodeNumber = episode,
            ),
        )
}

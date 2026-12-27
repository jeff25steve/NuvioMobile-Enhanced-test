package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarPremiereProgressTest {
    @Test
    fun standaloneMoviesCannotHideSeriesWithMatchingParentOrDerivedVideoIds() {
        val (contentIds, seriesIds) = calendarPremiereProgressIds(
            listOf(
                progress("tmdb:123", "movie", "tmdb:123"),
                progress("movie-alias", " FILM ", "tmdb:456:1:2"),
                progress("tmdb:789", "movie", "tmdb:789"),
            ),
        )
        val candidates = calendarPremiereCandidates(
            library = listOf(library("tmdb:123"), library("tmdb:456"), library("tt789")),
            progressContentIds = contentIds,
            progressSeriesIds = seriesIds,
            watchedContentIds = emptySet(),
            siblings = mapOf("tt789" to setOf("tmdb:789")),
            isDropped = { false },
            currentYear = 2026,
        )
        assertEquals(emptySet(), contentIds)
        assertEquals(emptySet(), seriesIds)
        assertEquals(listOf("tmdb:123", "tmdb:456", "tt789"), candidates.map { it.contentId })
    }

    @Test
    fun legacyAndEpisodicIdentityEvidenceRemainsUnchanged() {
        val entries = listOf(
            progress("series-parent", "series", "tt123:1:2", season = 1, episode = 2),
            progress("anime-parent", "anime", "kitsu:456:12"),
            progress("unknown-parent", "", "mal:789:8"),
            progress("legacy-episode", "movie", "tvdb:42:1:2", season = 1, episode = 2),
            progress("partial-episode", "film", "anilist:32:5", episode = 5),
            progress("same-id", "movie", "same-id"),
            progress("same-id", "show", "tt999:1:1"),
        )
        val (contentIds, seriesIds) = calendarPremiereProgressIds(entries)
        assertEquals(setOf("series-parent", "anime-parent", "unknown-parent", "legacy-episode", "partial-episode", "same-id"), contentIds)
        assertEquals(setOf("tt123", "kitsu:456", "mal:789", "tvdb:42", "anilist:32", "tt999"), seriesIds)
    }

    private fun library(id: String) = LibraryItem(
        id = id, type = "series", name = id, savedAtEpochMs = 1L,
    )

    private fun progress(
        id: String,
        type: String,
        videoId: String,
        season: Int? = null,
        episode: Int? = null,
    ) = WatchProgressEntry(
        contentType = type,
        parentMetaId = id,
        parentMetaType = type,
        videoId = videoId,
        title = id,
        seasonNumber = season,
        episodeNumber = episode,
        lastPositionMs = 100L,
        durationMs = 1000L,
        lastUpdatedEpochMs = 1L,
    )
}

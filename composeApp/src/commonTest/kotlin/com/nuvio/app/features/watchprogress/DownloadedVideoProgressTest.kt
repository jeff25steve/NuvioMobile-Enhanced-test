package com.nuvio.app.features.watchprogress

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class DownloadedVideoProgressTest {
    private fun entry(
        parent: String = "show-a",
        type: String = "series",
        season: Int? = 1,
        episode: Int? = 2,
        video: String = "shared-video",
        position: Long = 120_000L,
        updated: Long = 10L,
    ) = WatchProgressEntry(
        contentType = type,
        parentMetaId = parent,
        parentMetaType = type,
        videoId = video,
        title = "Fixture",
        seasonNumber = season,
        episodeNumber = episode,
        lastPositionMs = position,
        durationMs = 600_000L,
        lastUpdatedEpochMs = updated,
    )

    @Test
    fun reusedVideoIdCannotResumeAnUnrelatedParentTypeOrEpisode() {
        for (wrong in listOf(
            entry(parent = "show-b"),
            entry(type = "movie"),
            entry(season = 2),
            entry(episode = 3),
            entry(season = null),
            entry(episode = null),
        )) {
            assertNull(listOf(wrong).resolveProgressForDownloadedVideo("shared-video", "show-a", "series", 1, 2))
        }
    }

    @Test
    fun exactOlderCandidateWinsOverFresherUnrelatedAliases() {
        val exact = entry(position = 60_000L)
        val newerWrong = entry(parent = "show-b", updated = 100L)
        val sameParentWrongType = entry(type = "movie", updated = 101L)
        assertSame(exact, listOf(newerWrong, exact, sameParentWrongType)
            .resolveProgressForDownloadedVideo("shared-video", "show-a", "series", 1, 2))
    }

    @Test
    fun movieNullCoordinatesAreExactNotWildcards() {
        val movie = entry(type = "movie", season = null, episode = null)
        val malformed = movie.copy(seasonNumber = 1, episodeNumber = 2, lastUpdatedEpochMs = 20L)
        assertNull(listOf(malformed).resolveProgressForDownloadedVideo("shared-video", "show-a", "movie", null, null))
        assertSame(movie, listOf(malformed, movie).resolveProgressForDownloadedVideo("shared-video", "show-a", "movie", null, null))
    }

    @Test
    fun freshestExactRowPreservesExistingCompletionAndPositionSemantics() {
        val older = entry()
        val latest = older.copy(lastPositionMs = 480_000L, lastUpdatedEpochMs = 30L, isCompleted = true)
        val result = listOf(older, latest).resolveProgressForDownloadedVideo("shared-video", "show-a", "series", 1, 2)
        assertSame(latest, result)
        assertEquals(480_000L, result?.lastPositionMs)
        assertEquals(false, result?.isResumable)
        assertSame(latest, listOf(latest, older).resolveProgressForDownloadedVideo("shared-video", "show-a", "series", 1, 2))
    }

    @Test
    fun blankIdentityAndDifferentPlaybackIdDoNotResume() {
        assertNull(listOf(entry(video = "")).resolveProgressForDownloadedVideo("", "show-a", "series", 1, 2))
        assertNull(listOf(entry(parent = " ")).resolveProgressForDownloadedVideo("shared-video", " ", "series", 1, 2))
        assertNull(listOf(entry(type = "")).resolveProgressForDownloadedVideo("shared-video", "show-a", "", 1, 2))
        assertNull(listOf(entry()).resolveProgressForDownloadedVideo("different-video", "show-a", "series", 1, 2))
    }
}

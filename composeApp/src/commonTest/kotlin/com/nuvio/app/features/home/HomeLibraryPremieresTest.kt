package com.nuvio.app.features.home

import com.nuvio.app.features.library.LibraryCalendarDate
import com.nuvio.app.features.library.LibraryCalendarEvent
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.libraryPremiereRetryDelayMs
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.nextUpDismissKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomeLibraryPremieresTest {
    @Test
    fun `premiere cards include releases from seven days ahead through sixty days after air`() {
        val now = epoch("2026-12-06T12:00:00Z")
        val results = libraryPremiereItems(
            events = listOf(
                event("future", "2026-12-11T12:00:00Z"),
                event("too-far", "2026-12-14T12:00:00Z"),
                event("recent", "2026-11-06T12:00:00Z"),
                event("expired", "2026-10-06T12:00:00Z"),
            ),
            nowMs = now,
            dismissedNextUpKeys = emptySet(),
            showUnairedNextUp = true,
        )

        assertEquals(setOf("future", "recent"), results.keys)
        assertTrue(results.getValue("future").second.isPremiere)
        assertFalse(results.getValue("future").second.isReleaseAlert)
        assertTrue(results.getValue("recent").second.isReleaseAlert)
    }

    @Test
    fun `future premieres respect the show unaired preference`() {
        val results = libraryPremiereItems(
            events = listOf(event("future", "2026-12-11T12:00:00Z")),
            nowMs = epoch("2026-12-06T12:00:00Z"),
            dismissedNextUpKeys = emptySet(),
            showUnairedNextUp = false,
        )

        assertTrue(results.isEmpty())
    }

    @Test
    fun `dismissed premieres and incomplete metadata are not emitted`() {
        val dismissed = nextUpDismissKey("dismissed", 1, 0)
        val results = libraryPremiereItems(
            events = listOf(
                event("dismissed", "2026-12-11T12:00:00Z"),
                event("missing-video", "2026-12-11T12:00:00Z", videoId = null),
                event("second-episode", "2026-12-11T12:00:00Z", season = 1, episode = 2),
            ),
            nowMs = epoch("2026-12-06T12:00:00Z"),
            dismissedNextUpKeys = setOf(dismissed),
            showUnairedNextUp = true,
        )

        assertTrue(results.isEmpty())
    }

    @Test
    fun `normal next up items win over a premiere for the same show`() {
        val normal = ContinueWatchingItem(
            parentMetaId = "show",
            parentMetaType = "series",
            videoId = "normal-video",
            title = "Show",
            subtitle = "S1E2",
            imageUrl = "poster-show",
            seasonNumber = 1,
            episodeNumber = 2,
            resumePositionMs = 0L,
            durationMs = 0L,
            progressFraction = 0f,
        )
        val merged = mapOf("show" to (0L to normal))
            .withLibraryPremieres(
                libraryPremiereItems(
                    events = listOf(event("show", "2026-12-11T12:00:00Z")),
                    nowMs = epoch("2026-12-06T12:00:00Z"),
                    dismissedNextUpKeys = emptySet(),
                    showUnairedNextUp = true,
                ),
            )

        assertEquals(normal.videoId, merged.getValue("show").second.videoId)
    }

    @Test
    fun `next refresh wakes before the premiere display window opens`() {
        val now = epoch("2026-12-06T12:00:00Z")
        val next = nextLibraryPremiereChangeMs(
            events = listOf(event("future", "2026-12-16T12:00:00Z")),
            nowMs = now,
        )

        assertNotNull(next)
        assertEquals(epoch("2026-12-09T12:00:00Z"), next)
    }

    @Test
    fun `premiere retries back off exponentially and cap at six hours`() {
        assertEquals(30_000L, libraryPremiereRetryDelayMs(1))
        assertEquals(60_000L, libraryPremiereRetryDelayMs(2))
        assertEquals(6L * 60L * 60L * 1_000L, libraryPremiereRetryDelayMs(20))
    }

    @Test
    fun `premiere uses the episode title rather than the show name`() {
        val calendar = event("show", "2026-12-11T12:00:00Z").copy(
            title = "Show show",
            subtitle = "S1E1 - The Pilot - Part One",
        )
        val premiere = libraryPremiereItems(
            listOf(calendar), epoch("2026-12-06T12:00:00Z"), emptySet(), true,
        ).getValue("show").second
        assertEquals("Show show", premiere.title)
        assertEquals("The Pilot - Part One", premiere.episodeTitle)
    }

    @Test
    fun `premiere does not invent an episode title when calendar only has its number`() {
        val calendar = event("show", "2026-12-11T12:00:00Z").copy(title = "Show show")
        for (subtitle in listOf("S1E1", null, "S1E1 -  ", "S1E2 - Wrong slot")) {
            val premiere = libraryPremiereItems(
                listOf(calendar.copy(subtitle = subtitle)),
                epoch("2026-12-06T12:00:00Z"), emptySet(), true,
            ).getValue("show").second
            assertEquals(null, premiere.episodeTitle, subtitle)
        }
    }

    private fun event(
        id: String,
        release: String,
        season: Int = 1,
        episode: Int = 1,
        videoId: String? = "video-$id",
    ) = LibraryCalendarEvent(
        key = "episode:series:$id:$season:$episode:$release",
        date = LibraryCalendarDate(2026, 12, 6),
        rawReleaseInfo = release,
        item = LibraryItem(
            id = id,
            type = "series",
            name = "Show $id",
            poster = "poster-$id",
            banner = "backdrop-$id",
            savedAtEpochMs = 0L,
        ),
        title = "Episode",
        subtitle = "S${season}E$episode",
        seasonNumber = season,
        episodeNumber = episode,
        episodeThumbnailUrl = "thumb-$id",
        episodeVideoId = videoId,
    )

    private fun epoch(value: String): Long = value.toInstantEpochMs()

    private fun String.toInstantEpochMs(): Long =
        com.nuvio.app.core.time.parseEpisodeReleaseEpochMs(this)!!
}

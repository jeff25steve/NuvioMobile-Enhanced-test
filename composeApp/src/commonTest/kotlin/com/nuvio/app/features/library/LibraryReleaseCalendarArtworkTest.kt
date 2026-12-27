package com.nuvio.app.features.library

import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryReleaseCalendarArtworkTest {
    @Test
    fun `watched marks suppress episode artwork blur`() {
        val event = event()
        val watched = watchedItemKeys("series", "show", 1, 1)

        assertTrue(isLibraryCalendarEpisodeWatched(event, watched, emptySet()))
        assertFalse(
            shouldBlurLibraryCalendarArtwork(
                event = event,
                blurUnwatchedEpisodes = true,
                useEpisodeThumbnails = true,
                isWatched = true,
            ),
        )
    }

    @Test
    fun `completed watch progress counts as watched`() {
        val completed = WatchProgressEntry(
            contentType = "series",
            parentMetaId = "show",
            parentMetaType = "series",
            videoId = "show:S01E01",
            title = "Episode",
            seasonNumber = 1,
            episodeNumber = 1,
            lastPositionMs = 2_000L,
            durationMs = 2_000L,
            lastUpdatedEpochMs = 1L,
            isCompleted = true,
        )
        val completedKeys = completedLibraryCalendarEpisodeKeys(listOf(completed))

        assertTrue(isLibraryCalendarEpisodeWatched(event(), emptySet(), completedKeys))
    }

    @Test
    fun `Simkl anime watched fallback is consulted for anime episodes`() {
        val watched = isLibraryCalendarEpisodeWatched(
            event().copy(episodeVideoId = "simkl-video"),
            watchedKeys = emptySet(),
            completedEpisodeKeys = emptySet(),
            animeWatched = { videoId, episode -> videoId == "simkl-video" && episode == 1 },
        )

        assertTrue(watched)
    }

    @Test
    fun `episode thumbnail preference selects the correct artwork source`() {
        val event = event()

        assertEquals("episode-thumb", libraryCalendarArtworkUrl(event, useEpisodeThumbnails = true))
        assertEquals("series-backdrop", libraryCalendarArtworkUrl(event, useEpisodeThumbnails = false))
    }

    @Test
    fun `only an enabled unwatched episode thumbnail is blurred`() {
        val event = event()

        assertTrue(shouldBlurLibraryCalendarArtwork(event, true, true, isWatched = false))
        assertFalse(shouldBlurLibraryCalendarArtwork(event, true, false, isWatched = false))
        assertFalse(shouldBlurLibraryCalendarArtwork(event, false, true, isWatched = false))
        assertFalse(shouldBlurLibraryCalendarArtwork(event, true, true, isWatched = true))
    }

    @Test
    fun `fallback episode thumbnail still honors unwatched blur when series artwork is absent`() {
        val missingSeries = event().let { it.copy(item = it.item.copy(banner = null, poster = null)) }
        for (useEpisodeThumbnails in listOf(false, true)) {
            assertEquals("episode-thumb", libraryCalendarArtworkUrl(missingSeries, useEpisodeThumbnails))
            assertTrue(shouldBlurLibraryCalendarArtwork(missingSeries, true, useEpisodeThumbnails, isWatched = false))
            assertFalse(shouldBlurLibraryCalendarArtwork(missingSeries, true, useEpisodeThumbnails, isWatched = true))
            assertFalse(shouldBlurLibraryCalendarArtwork(missingSeries, false, useEpisodeThumbnails, isWatched = false))
        }
    }

    @Test
    fun `blank artwork does not mask a valid fallback or trigger blur on series art`() {
        val original = event()
        val blankBanner = original.copy(item = original.item.copy(banner = " "))
        assertEquals("series-poster", libraryCalendarArtworkUrl(blankBanner, useEpisodeThumbnails = false))
        assertFalse(shouldBlurLibraryCalendarArtwork(blankBanner, true, false, isWatched = false))

        val blankSeries = original.copy(item = original.item.copy(banner = "", poster = " "))
        assertEquals("episode-thumb", libraryCalendarArtworkUrl(blankSeries, useEpisodeThumbnails = false))
        assertTrue(shouldBlurLibraryCalendarArtwork(blankSeries, true, false, isWatched = false))

        val blankThumbnail = original.copy(episodeThumbnailUrl = " ")
        assertEquals("series-backdrop", libraryCalendarArtworkUrl(blankThumbnail, useEpisodeThumbnails = true))
        assertFalse(shouldBlurLibraryCalendarArtwork(blankThumbnail, true, true, isWatched = false))
        val noArtwork = blankSeries.copy(episodeThumbnailUrl = "")
        assertEquals(null, libraryCalendarArtworkUrl(noArtwork, useEpisodeThumbnails = false))
        assertEquals(null, libraryCalendarArtworkUrl(noArtwork, useEpisodeThumbnails = true))
        assertFalse(shouldBlurLibraryCalendarArtwork(noArtwork, true, true, isWatched = false))
    }

    @Test
    fun `duplicate anime episodes from sibling entries are shown once`() {
        val first = event().copy(item = event().item.copy(id = "anime-one"))
        val duplicate = event().copy(item = event().item.copy(id = "anime-two"))
        val otherEpisode = event().copy(
            item = event().item.copy(id = "anime-three"),
            episodeNumber = 2,
        )

        assertEquals(
            listOf("anime-one", "anime-three"),
            listOf(first, duplicate, otherEpisode).deduplicatedLibraryCalendarEvents().map { it.item.id },
        )
    }

    @Test
    fun `episodes with different release instants are not collapsed`() {
        val first = event().copy(item = event().item.copy(id = "anime-one"))
        val later = first.copy(item = first.item.copy(id = "anime-two"), rawReleaseInfo = "2026-12-10T10:00:00Z")

        assertEquals(2, listOf(first, later).deduplicatedLibraryCalendarEvents().size)
    }

    private fun event() = LibraryCalendarEvent(
        key = "episode:series:show:1:1:2026-12-10",
        date = LibraryCalendarDate(2026, 12, 10),
        rawReleaseInfo = "2026-12-10T09:00:00Z",
        item = LibraryItem(
            id = "show",
            type = "anime",
            name = "Example Anime",
            poster = "series-poster",
            banner = "series-backdrop",
            savedAtEpochMs = 0L,
        ),
        title = "Example Anime",
        imageUrl = "episode-thumb",
        subtitle = "S1E1",
        seasonNumber = 1,
        episodeNumber = 1,
        episodeThumbnailUrl = "episode-thumb",
        episodeVideoId = "video-1",
    )
}

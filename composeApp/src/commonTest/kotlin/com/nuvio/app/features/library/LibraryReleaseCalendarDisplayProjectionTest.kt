package com.nuvio.app.features.library

import com.nuvio.app.features.watched.watchedItemKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryReleaseCalendarDisplayProjectionTest {
    @Test
    fun `blur disabled never reads completion history or anime watched state`() {
        val history = lazy<Set<String>> { error("unused completion history") }
        val events = listOf(event(), event().copy(key = "other", episodeNumber = 2))
        val projected = projectLibraryCalendarDisplayEvents(
            events, useEpisodeThumbnails = true, blurUnwatchedEpisodes = false,
            watchedKeys = emptySet(), completedEpisodeKeys = history,
            animeWatched = { _, _ -> error("unused anime lookup") },
        )

        assertEquals(events.map { it.copy(imageUrl = "episode-thumb", blurArtwork = false) }, projected)
        assertFalse(history.isInitialized())
    }

    @Test
    fun `series artwork never requires episode watched state`() {
        val history = lazy<Set<String>> { error("unused completion history") }
        val original = event().copy(blurArtwork = true)
        val projected = projectLibraryCalendarDisplayEvents(
            listOf(original), useEpisodeThumbnails = false, blurUnwatchedEpisodes = true,
            watchedKeys = emptySet(), completedEpisodeKeys = history,
            animeWatched = { _, _ -> error("unused anime lookup") },
        )

        assertEquals(listOf(original.copy(imageUrl = "series-backdrop", blurArtwork = false)), projected)
        assertFalse(history.isInitialized())
    }

    @Test
    fun `fallback thumbnail still uses all watched sources in original order`() {
        val events = (1..4).map { episode ->
            event().let { original ->
                original.copy(
                    key = "episode-$episode",
                    item = original.item.copy(banner = null, poster = null),
                    episodeNumber = episode,
                )
            }
        }
        var historyReads = 0
        val history = lazy {
            historyReads++
            watchedItemKeys("series", "show", 1, 2)
        }
        val animeCalls = mutableListOf<Int>()
        val projected = projectLibraryCalendarDisplayEvents(
            events, useEpisodeThumbnails = false, blurUnwatchedEpisodes = true,
            watchedKeys = watchedItemKeys("series", "show", 1, 1),
            completedEpisodeKeys = history,
            animeWatched = { _, episode -> animeCalls += episode; episode == 3 },
        )

        assertEquals(events.mapIndexed { index, event ->
            event.copy(imageUrl = "episode-thumb", blurArtwork = index == 3)
        }, projected)
        assertTrue(history.isInitialized())
        assertEquals(1, historyReads)
        assertEquals(listOf(3, 4), animeCalls)
    }

    @Test
    fun `projection preserves eager artwork output for all settings and missing sources`() {
        val original = event().copy(blurArtwork = true)
        val variants = listOf(
            original,
            original.copy(episodeThumbnailUrl = " "),
            original.copy(item = original.item.copy(banner = null, poster = " ")),
            original.copy(item = original.item.copy(banner = null, poster = null), episodeThumbnailUrl = null),
            original.copy(seasonNumber = null, episodeNumber = null),
        )
        val episodeKeys = watchedItemKeys("series", "show", 1, 1)
        for (useThumbnails in listOf(false, true)) {
            for (blur in listOf(false, true)) {
                for (watched in listOf(emptySet(), episodeKeys)) {
                    for (completed in listOf(emptySet(), episodeKeys)) {
                        for (fallback in listOf(false, true)) {
                            val animeWatched: (String, Int) -> Boolean = { _, _ -> fallback }
                            val expected = variants.map { event ->
                                event.copy(
                                    imageUrl = libraryCalendarArtworkUrl(event, useThumbnails),
                                    blurArtwork = shouldBlurLibraryCalendarArtwork(
                                        event, blur, useThumbnails,
                                        isLibraryCalendarEpisodeWatched(event, watched, completed, animeWatched),
                                    ),
                                )
                            }
                            assertEquals(expected, projectLibraryCalendarDisplayEvents(
                                variants, useThumbnails, blur, watched, lazyOf(completed), animeWatched,
                            ))
                        }
                    }
                }
            }
        }
    }

    private fun event() = LibraryCalendarEvent(
        key = "episode", date = LibraryCalendarDate(2026, 12, 10),
        rawReleaseInfo = "2026-12-10T09:00:00Z",
        item = LibraryItem(
            id = "show", type = "anime", name = "Example",
            poster = "series-poster", banner = "series-backdrop", savedAtEpochMs = 0L,
        ),
        title = "Example", seasonNumber = 1, episodeNumber = 1,
        episodeThumbnailUrl = "episode-thumb", episodeVideoId = "video-1",
    )
}

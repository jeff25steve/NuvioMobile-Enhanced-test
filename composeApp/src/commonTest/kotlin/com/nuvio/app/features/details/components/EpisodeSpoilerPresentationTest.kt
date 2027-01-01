package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeSpoilerPresentationTest {
    private val video = MetaVideo(
        id = "exact-episode", title = "The secret ending", season = 1, episode = 2,
        overview = "A surprise revelation", thumbnail = "https://example.test/episode.jpg",
    )

    @Test
    fun onlyOptedInUnwatchedEpisodicTextIsHiddenAndOriginalPayloadIsUnchanged() {
        assertTrue(hideEpisodeBrowsingText(enabled = true, isEpisodic = true, isWatched = false))
        assertFalse(hideEpisodeBrowsingText(enabled = false, isEpisodic = true, isWatched = false))
        assertFalse(hideEpisodeBrowsingText(enabled = true, isEpisodic = false, isWatched = false))
        assertFalse(hideEpisodeBrowsingText(enabled = true, isEpisodic = true, isWatched = true))

        val hidden = episodeBrowsingText(video, hidden = true, revealedTitle = video.title, neutralTitle = "Episode 2")
        assertEquals("Episode 2", hidden.title)
        assertNull(hidden.overview)
        assertNull(hidden.artworkDescription)
        val revealed = episodeBrowsingText(video, hidden = false, revealedTitle = "Localized title", neutralTitle = "Episode 2")
        assertEquals("Localized title", revealed.title)
        assertEquals(video.overview, revealed.overview)
        assertEquals(video.title, revealed.artworkDescription)
        assertEquals("The secret ending", video.title)
        assertEquals("A surprise revelation", video.overview)
        assertEquals("exact-episode", video.id)
    }

    @Test
    fun hiddenTextCannotBeInferredThroughSearchButExactEpisodeNumberStillWorks() {
        assertFalse(video.matchesEpisodeBrowsingQuery("secret", null, hidden = true))
        assertFalse(video.matchesEpisodeBrowsingQuery("revelation", null, hidden = true))
        assertTrue(video.matchesEpisodeBrowsingQuery("2", 2, hidden = true))
        assertFalse(video.matchesEpisodeBrowsingQuery("3", 3, hidden = true))
        assertTrue(video.matchesEpisodeBrowsingQuery("SECRET", null, hidden = false))
        assertTrue(video.matchesEpisodeBrowsingQuery("revelation", null, hidden = false))
    }
    @Test
    fun actualNavigatorFiltersOnlyWatchedTextAndPreservesNumericRouteAndOrder() {
        val watched = video.copy(id = "watched", episode = 4)
        val rows = listOf(video, watched)
        val isWatched: (MetaVideo) -> Boolean = { it.id == watched.id }
        for (sort in EpisodeSortOrder.entries) {
            assertEquals(
                rows.filteredAndSortedForNavigator("secret", sort, isWatched),
                rows.filteredAndSortedForNavigator("secret", sort, false, isWatched),
            )
            assertEquals(listOf(watched), rows.filteredAndSortedForNavigator("secret", sort, true, isWatched))
            assertEquals(listOf(watched), rows.filteredAndSortedForNavigator("revelation", sort, true, isWatched))
            assertEquals(listOf(video), rows.filteredAndSortedForNavigator("2", sort, true, isWatched))
            assertEquals(emptyList(), rows.filteredAndSortedForNavigator("9", sort, true, isWatched))
        }
    }
}

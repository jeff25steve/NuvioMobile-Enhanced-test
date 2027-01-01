package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals

class EpisodeNavigatorOrderingTest {
    @Test
    fun `unwatched first performs one classification per matching episode and preserves stable order`() {
        val episodes = List(1_000) { index ->
            MetaVideo(
                id = "episode-$index",
                title = "Episode $index",
                season = 1,
                episode = index + 1,
            )
        }
        val watched: (MetaVideo) -> Boolean = { (it.episode ?: 0) % 2 == 0 }
        val expected = episodes.sortedBy(watched)
        var calls = 0

        val actual = episodes.filteredAndSortedForNavigator("", EpisodeSortOrder.UnwatchedFirst) {
            calls++
            watched(it)
        }

        assertEquals(expected, actual)
        assertEquals(1_000, calls, "Only one watched classification per matching episode is necessary.")
    }

    @Test
    fun `singleton unwatched ordering remains a snapshot of a mutable input`() {
        val episode = MetaVideo(id = "one", title = "One")
        val source = mutableListOf(episode)
        val sorted = source.filteredAndSortedForNavigator("", EpisodeSortOrder.UnwatchedFirst) { false }
        source.clear()
        assertEquals(listOf(episode), sorted)
    }

    @Test
    fun `all sorts and query modes preserve reference behavior for missing fields and ties`() {
        val episodes = listOf(
            MetaVideo(id = "special", title = "Overview 2", season = 0, episode = null),
            MetaVideo(id = "a", title = "Mixed", season = 1, episode = 2, imdbRating = 8.0, released = "2026-01-02"),
            MetaVideo(id = "b", title = "Other", season = 1, episode = 3, overview = "mIxEd", tmdbRating = 8.0),
            MetaVideo(id = "c", title = "Mixed 2147483648", season = 1, episode = 4, rating = 8.0, released = "2026-01-02"),
            MetaVideo(id = "d", title = "No rating", season = 1, episode = null, overview = "Episode 3"),
            MetaVideo(id = "e", title = "later", season = 2, episode = 1, imdbRating = 7.0, released = "2026-02-01"),
            MetaVideo(id = "unknown", title = "Unknown season", season = null, episode = null),
        )
        val watchedIds = setOf("special", "b", "d")
        val watched: (MetaVideo) -> Boolean = { it.id in watchedIds }
        for (sort in EpisodeSortOrder.entries) {
            for (query in listOf("", " ", "2", " 02 ", "+3", "2147483648", "mIxEd", "overview", "missing")) {
                assertEquals(
                    reference(episodes, query, sort, watched),
                    episodes.filteredAndSortedForNavigator(query, sort, watched),
                    "sort=$sort query=$query",
                )
            }
        }
        assertEquals(emptyList(), emptyList<MetaVideo>().filteredAndSortedForNavigator("", EpisodeSortOrder.UnwatchedFirst, watched))
        assertEquals(listOf(episodes.first()), listOf(episodes.first()).filteredAndSortedForNavigator("", EpisodeSortOrder.UnwatchedFirst, watched))
    }

    @Test
    fun shortestFirstKeepsTiesStableAndUnknownRuntimesLast() {
        val episodes = listOf(null, 45, 0, 22, -1, 22, 60).mapIndexed { index, minutes ->
            MetaVideo(id = "$index", title = if (index == 6) "Bonus" else "Story", runtime = minutes)
        }
        val ordered = episodes.filteredAndSortedForNavigator("story", EpisodeSortOrder.ShortestFirst) { error("unused") }
        assertEquals(listOf("3", "5", "1", "0", "2", "4"), ordered.map { it.id })
    }

    private fun reference(
        episodes: List<MetaVideo>,
        query: String,
        sort: EpisodeSortOrder,
        watched: (MetaVideo) -> Boolean,
    ): List<MetaVideo> {
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) episodes else episodes.filter { episode ->
            (trimmed.toIntOrNull()?.let { it == episode.episode } == true) ||
                episode.title.contains(trimmed, ignoreCase = true) ||
                episode.overview?.contains(trimmed, ignoreCase = true) == true
        }
        return when (sort) {
            EpisodeSortOrder.FirstToLast -> filtered
            EpisodeSortOrder.LastToFirst -> filtered.asReversed()
            EpisodeSortOrder.HighestRated -> filtered.sortedByDescending { it.imdbRating ?: it.tmdbRating ?: it.rating ?: -1.0 }
            EpisodeSortOrder.ShortestFirst -> filtered.sortedBy { it.runtime?.takeIf { minutes -> minutes > 0 } ?: Int.MAX_VALUE }
            EpisodeSortOrder.NewestAired -> filtered.sortedByDescending { it.released.orEmpty() }
            EpisodeSortOrder.UnwatchedFirst -> filtered.sortedBy(watched)
        }
    }
}

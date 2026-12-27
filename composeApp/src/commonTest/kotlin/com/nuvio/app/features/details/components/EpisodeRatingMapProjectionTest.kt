package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.EpisodeRatingsVisibility
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SPECIALS_SEASON_NUMBER
import com.nuvio.app.features.details.groupedEpisodesForDisplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeRatingMapProjectionTest {
    @Test
    fun `show all eliminates watched classification and changing watched keys`() {
        val meta = MetaDetails("show", "series", "Show", videos = List(1_000) { index ->
            MetaVideo("ep-$index", "Episode $index", season = 1, episode = index + 1, rating = 7.5)
        })
        var calls = 0
        val before: (MetaVideo) -> Boolean = { calls++; false }
        val after: (MetaVideo) -> Boolean = { calls++; true }
        val visibility = EpisodeRatingsVisibility.SHOW_ALL
        val oldProjection = reference(meta, visibility, before)
        assertEquals(1_000, calls)
        calls = 0
        val first = buildRatingMapSeasons(meta, visibility, before)
        val second = buildRatingMapSeasons(meta, visibility, after)
        assertEquals(0, calls, "Show-all ratings do not depend on watched membership")
        assertTrue(oldProjection == first && first == second, "All cells, ordering and scores are unchanged")
        assertNull(visibility.ratingMapWatchedPredicate(before))
        assertNull(visibility.ratingMapWatchedPredicate(after))
        assertEquals(1_000, first.single().visibleRated.size)
        assertEquals(7.5, first.single().average)
    }

    @Test
    fun `all visibility modes retain exact projection and hide unwatched scores only when requested`() {
        val videos = listOf(
            MetaVideo("s2", "Later", season = 2, episode = 1, imdbRating = 8.5),
            MetaVideo("first", "First", season = 1, episode = 1, released = "2024-01-01", imdbRating = 8.0, tmdbRating = 9.0),
            MetaVideo("duplicate", "Later duplicate", season = 1, episode = 1, released = "2024-01-02", rating = 10.0),
            MetaVideo("second", "Second", season = 1, episode = 2, imdbRating = 0.0, tmdbRating = 7.5),
            MetaVideo("third", "Third", season = 1, episode = 3, rating = 6.0),
            MetaVideo("unrated", "Unrated", season = 1, episode = 4, rating = -1.0),
            MetaVideo("special", "Special", season = 0, episode = 1, rating = 9.1),
            MetaVideo("no-episode", "Missing episode", season = 1, rating = 9.2),
            MetaVideo("no-season", "Missing season", episode = 1, rating = 9.3),
        )
        val meta = MetaDetails("show", "series", "Show", videos = videos)
        val watchSets = listOf(emptySet(), setOf("first", "third"), setOf("first", "second", "third", "s2"))
        for (visibility in EpisodeRatingsVisibility.entries) {
            for (watched in watchSets) {
                val predicate: (MetaVideo) -> Boolean = { it.id in watched }
                val expected = reference(meta, visibility, predicate)
                var calls = 0
                val actual = buildRatingMapSeasons(meta, visibility) { video -> calls++; predicate(video) }
                assertEquals(expected, actual, "visibility=$visibility watched=$watched")
                assertEquals(expected.map { it.average }, actual.map { it.average })
                assertEquals(expected.map { it.visibleRated }, actual.map { it.visibleRated })
                assertEquals(if (visibility == EpisodeRatingsVisibility.HIDE_UNWATCHED_EPISODES) 4 else 0, calls)
            }
        }
        val hideUnwatched = EpisodeRatingsVisibility.HIDE_UNWATCHED_EPISODES
        val before: (MetaVideo) -> Boolean = { false }
        val after: (MetaVideo) -> Boolean = { true }
        assertTrue(hideUnwatched.ratingMapWatchedPredicate(before) === before)
        assertTrue(hideUnwatched.ratingMapWatchedPredicate(after) === after)
        assertTrue(buildRatingMapSeasons(meta, hideUnwatched, before).all { it.visibleRated.isEmpty() })
        assertEquals(4, buildRatingMapSeasons(meta, hideUnwatched, after).sumOf { it.visibleRated.size })
        assertNull(EpisodeRatingsVisibility.HIDE_EPISODES.ratingMapWatchedPredicate(after))
    }

    @Test
    fun `eligibility stops at two qualifying raw ratings without changing filtering rules`() {
        var reads = 0
        val rows = object : AbstractList<MetaVideo>() {
            override val size = 1_000
            override fun get(index: Int): MetaVideo {
                reads++
                return MetaVideo("ep-$index", "Episode $index", season = 1, episode = index + 1, rating = 7.5)
            }
        }
        val meta = MetaDetails("show", "series", "Show", videos = rows)
        assertTrue(meta.hasEpisodeRatingMap())
        assertEquals(2, reads)
        assertFalse(meta.copy(type = "movie").hasEpisodeRatingMap())
        assertEquals(2, reads)
        val first = MetaVideo("one", "One", season = 1, episode = 1, imdbRating = 8.0)
        val special = first.copy(id = "special", season = 0)
        val invalid = first.copy(id = "invalid", episode = null)
        val noRating = first.copy(id = "no-rating", imdbRating = null, rating = 0.0)
        assertFalse(meta.copy(videos = listOf(first, special, invalid, noRating)).hasEpisodeRatingMap())
        // The existing eligibility contract counts qualifying raw rows, not display cells.
        assertTrue(meta.copy(videos = listOf(first, first.copy(id = "duplicate"))).hasEpisodeRatingMap())
    }

    private fun reference(
        meta: MetaDetails,
        visibility: EpisodeRatingsVisibility,
        isWatched: (MetaVideo) -> Boolean,
    ): List<RatingMapSeason> {
        if (!visibility.showRatings) return emptyList()
        return meta.groupedEpisodesForDisplay()
            .filterKeys { it > SPECIALS_SEASON_NUMBER }
            .toList()
            .sortedBy { it.first }
            .map { (season, episodes) ->
                RatingMapSeason(
                    number = season,
                    cells = episodes.filter { it.episode != null }.distinctBy { it.episode }.map { video ->
                        val score = video.imdbRating?.takeIf { it > 0.0 }?.let { it to RatingMapSource.IMDB }
                            ?: video.tmdbRating?.takeIf { it > 0.0 }?.let { it to RatingMapSource.TMDB }
                            ?: video.rating?.takeIf { it > 0.0 }?.let { it to RatingMapSource.OTHER }
                        RatingMapCell(
                            video = video,
                            season = season,
                            episode = video.episode ?: 0,
                            rating = score?.first,
                            source = score?.second,
                            isHidden = score != null && !visibility.showRating(isWatched(video)),
                        )
                    },
                )
            }
            .filter { it.cells.isNotEmpty() }
    }
}

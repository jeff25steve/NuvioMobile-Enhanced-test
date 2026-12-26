package com.nuvio.app.features.details

import com.nuvio.app.features.watching.domain.WatchingContentRef
import com.nuvio.app.features.watching.domain.WatchingReleasedEpisode
import com.nuvio.app.features.watching.domain.nextReleasedEpisodeAfter
import kotlin.test.Test
import kotlin.test.assertEquals

class NextEpisodeDuplicateRowsTest {
    private val content = WatchingContentRef("series", "show")

    private fun video(id: String, season: Int, episode: Int, available: Boolean = true) =
        MetaVideo(id = id, title = id, released = "2000-01-01", available = available, season = season, episode = episode)

    private fun verify(videos: List<MetaVideo>, season: Int, episode: Int, expected: String?) {
        val domain = videos.map {
            WatchingReleasedEpisode(
                videoId = it.id, seasonNumber = it.season, episodeNumber = it.episode,
                title = it.title, releasedDate = it.released, available = it.available,
            )
        }
        val domainNext = nextReleasedEpisodeAfter(content, domain, season, episode, "2026-12-25")?.videoId
        val meta = MetaDetails(id = content.id, type = content.type, name = "Show", videos = videos)
        val detailsNext = meta.nextReleasedEpisodeAfter(season, episode, "2026-12-25")?.id
        assertEquals(expected to expected, domainNext to detailsNext)
    }

    @Test
    fun `duplicate rows of a completed episode do not become next up`() {
        verify(listOf(video("a", 1, 1), video("b", 1, 1), video("next", 1, 2)), 1, 1, "next")
    }

    @Test
    fun `completed final episode with duplicate rows has no next up`() {
        verify(listOf(video("a", 1, 1), video("b", 1, 1)), 1, 1, null)
    }

    @Test
    fun `absolute numbering counts distinct main episodes and ignores specials`() {
        verify(listOf(
            video("special", 0, 1), video("a", 1, 1), video("b", 1, 1), video("two", 1, 2),
            video("three", 2, 1), video("four", 2, 2),
        ), 1, 3, "four")
    }

    @Test
    fun `distinct next episode retains eligible provider variants`() {
        // An unavailable variant must not hide a later released representation of the same slot.
        val unavailable = video("a", 1, 2, available = false).copy(released = null)
        verify(listOf(video("watched", 1, 1), unavailable, video("b", 1, 2)), 1, 1, "b")
    }
}

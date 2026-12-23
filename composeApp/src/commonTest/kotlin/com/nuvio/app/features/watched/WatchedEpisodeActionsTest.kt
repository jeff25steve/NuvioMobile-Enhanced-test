package com.nuvio.app.features.watched

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchedEpisodeActionsTest {
    private val today = "2026-01-01"
    private val pilot = MetaVideo("pilot", "Pilot", season = 1, episode = 1)
    private val show = MetaDetails(id = "show", type = "series", name = "Show")

    @Test
    fun fullSeriesCheckReadsCatalogueOnceAndPreservesCallbackOrder() {
        var reads = 0
        val videos = object : AbstractList<MetaVideo>() {
            override val size = 100
            override fun get(index: Int): MetaVideo {
                reads++
                return pilot.copy(id = "video-$index", episode = size - index)
            }
        }
        val checked = mutableListOf<Int?>()
        assertTrue(show.copy(videos = videos).hasWatchedAllMainSeasonEpisodes(today) {
            checked.add(it.episode)
        })
        assertEquals((1..100).toList(), checked.toList())
        assertEquals(videos.size, reads)
    }

    @Test
    fun duplicateIdsUseFirstSortedVideoForChecksAndKeepAllMatchesForLists() {
        val duplicate = pilot.copy(episode = 2)
        val special = pilot.copy(id = "extra", season = 0)
        val unavailable = pilot.copy(id = "later", episode = 3, available = false)
        val meta = show.copy(videos = listOf(duplicate, special, unavailable, pilot))
        val checked = mutableListOf<MetaVideo>()
        assertTrue(meta.hasWatchedAllMainSeasonEpisodes(today) { checked.add(it) })
        assertEquals(listOf(pilot, pilot), checked)
        assertEquals(listOf(pilot, duplicate), meta.releasedMainSeasonEpisodes(today))
        assertEquals(listOf(pilot, duplicate, special), meta.releasedPlayableEpisodes(today))
        assertFalse(show.copy(videos = listOf(special, unavailable)).hasWatchedAllMainSeasonEpisodes(today) {
            error("No eligible episodes")
        })
    }

    @Test
    fun releaseListsReadTheCatalogueOnlyOnceEach() {
        var reads = 0
        val videos = object : AbstractList<MetaVideo>() {
            override val size = 1
            override fun get(index: Int): MetaVideo {
                reads++
                return pilot
            }
        }
        val meta = show.copy(videos = videos)
        assertEquals(listOf(pilot), meta.releasedPlayableEpisodes(today))
        assertEquals(listOf(pilot), meta.releasedMainSeasonEpisodes(today))
        assertEquals(2, reads)
    }
}

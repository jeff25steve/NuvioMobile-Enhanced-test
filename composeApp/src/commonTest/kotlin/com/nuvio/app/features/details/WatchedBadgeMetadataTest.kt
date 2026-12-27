package com.nuvio.app.features.details

import com.nuvio.app.features.tmdb.TmdbEpisodeEnrichment
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.watched.episodePlaybackId
import com.nuvio.app.features.watched.hasWatchedAllMainSeasonEpisodes
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WatchedBadgeMetadataTest {
    private val pilot = MetaVideo("pilot", "Pilot", season = 1, episode = 1, released = "2024-01-01")
    private val show = MetaDetails(id = "tt1", type = "series", name = "Show", videos = listOf(pilot))

    @Test
    fun badgePassKeepsProviderPriorityAndSkipsPresentationForEveryCandidate() = runTest {
        val calls = mutableListOf<Int>()
        val selected = resolveMetaFromManifests("series", listOf(1, 2, 3)) { provider ->
            calls += provider
            val base = if (provider == 1) show.copy(videos = emptyList()) else show
            AddonMetaPurpose.WatchedBadge.select(base) { error("Unexpected presentation request") }
        }
        assertEquals(listOf(1, 2), calls)
        assertEquals(1, selected?.manifest)
        assertEquals(show.videos, selected?.meta?.videos)
    }

    @Test
    fun presentationFetchStillEnrichesEvenWhenTheCallerDoesNotStoreTheResult() {
        val localized = show.copy(name = "Localized")
        assertSame(localized, AddonMetaPurpose.Display.select(show) { localized })
    }

    @Test
    fun episodeArtworkAndLocalizationDoNotDetermineWatchedOrPlaybackIdentity() {
        val next = pilot.copy(id = "next", episode = 2, released = "2030-01-01", available = false)
        val base = show.copy(videos = listOf(pilot, next, pilot.copy(id = "extra", season = 0)))
        val localized = TmdbMetadataService.applyEnrichment(
            meta = base,
            enrichment = null,
            episodeMap = mapOf(
                (1 to 1) to TmdbEpisodeEnrichment(title = "Localized pilot", thumbnail = "image"),
                (1 to 2) to TmdbEpisodeEnrichment(title = "Localized next", airDate = "2020-01-01"),
            ),
            settings = TmdbSettings(),
        )
        assertEquals("Localized pilot", localized.videos.first().title)
        assertEquals(next.released, localized.videos[1].released)
        assertFalse(localized.videos[1].available)
        for (meta in listOf(base, localized)) {
            assertEquals(base.videos.map(base::episodePlaybackId), meta.videos.map(meta::episodePlaybackId))
            assertTrue(meta.hasWatchedAllMainSeasonEpisodes("2026-01-01") { it.id == "pilot" })
            assertFalse(meta.hasWatchedAllMainSeasonEpisodes("2026-01-01") { false })
        }
    }
}

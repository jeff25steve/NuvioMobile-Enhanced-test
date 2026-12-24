package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.tracking.WatchProgressSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchProgressMetadataProjectionTest {
    @Test
    fun `provider metadata enriches display fields without replacing progress ownership`() {
        val raw = entry(source = WatchProgressSourceSimklPlayback)
        val overlay = ProviderProgressMetadataOverlay()
        overlay.put(
            source = WatchProgressSource.SIMKL,
            key = raw.metadataKey(),
            metadata = metadata(),
        )

        val enriched = overlay.project(
            source = WatchProgressSource.SIMKL,
            entries = listOf(raw),
        ).single()

        assertEquals("Addon title", enriched.title)
        assertEquals("addon-poster", enriched.poster)
        assertEquals("addon-background", enriched.background)
        assertEquals("addon-logo", enriched.logo)
        assertEquals("Episode title", enriched.episodeTitle)
        assertEquals("episode-thumbnail", enriched.episodeThumbnail)
        assertEquals("Episode overview", enriched.pauseDescription)
        assertEquals(raw.progressKey, enriched.progressKey)
        assertEquals(raw.progressPercent, enriched.progressPercent)
        assertEquals(raw.lastPositionMs, enriched.lastPositionMs)
        assertEquals(raw.source, enriched.source)
    }

    @Test
    fun `provider metadata never crosses source boundaries`() {
        val raw = entry(source = WatchProgressSourceSimklPlayback)
        val overlay = ProviderProgressMetadataOverlay()
        overlay.put(
            source = WatchProgressSource.SIMKL,
            key = raw.metadataKey(),
            metadata = metadata(),
        )

        val projected = overlay.project(
            source = WatchProgressSource.TRAKT,
            entries = listOf(raw),
        ).single()

        assertEquals(raw, projected)
        assertNull(projected.background)
        assertNull(projected.episodeThumbnail)
    }


    @Test
    fun `projection can exclude rows after metadata enrichment in the same pass`() {
        val raw = entry(source = WatchProgressSourceSimklPlayback)
        val excluded = raw.copy(
            parentMetaId = "live-tv-channel",
            parentMetaType = "tv",
            progressKey = "live-tv-row",
            title = "Live channel",
        )
        val overlay = ProviderProgressMetadataOverlay()
        overlay.put(
            source = WatchProgressSource.SIMKL,
            key = raw.metadataKey(),
            metadata = metadata(),
        )

        val projected = overlay.project(
            source = WatchProgressSource.SIMKL,
            entries = listOf(excluded, raw),
            exclude = { it.parentMetaId == "live-tv-channel" },
        )

        assertEquals(listOf(raw.progressKey), projected.map { it.progressKey })
        assertEquals("Addon title", projected.single().title)
    }

    @Test
    fun `large progress history scans metadata episodes at most once`() {
        val raw = entry(source = WatchProgressSourceSimklPlayback)
        val rows = (1..300).map { episode ->
            raw.copy(episodeNumber = episode, progressKey = "row:$episode")
        }
        val ordered = (1..1_000).map { episode ->
            MetaVideo(id = "video:$episode", title = "Episode $episode", season = 1, episode = episode)
        }.reversed()
        val videos = CountingVideos(ordered)
        val overlay = ProviderProgressMetadataOverlay()
        overlay.put(WatchProgressSource.SIMKL, raw.metadataKey(), metadata().copy(videos = videos))
        videos.reads = 0

        val projected = overlay.project(WatchProgressSource.SIMKL, rows)

        assertEquals(rows.map { "Episode ${it.episodeNumber}" }, projected.map { it.episodeTitle })
        assertEquals(rows.map { it.progressKey }, projected.map { it.progressKey })
        assertTrue(videos.reads <= ordered.size, "Repeated episode scans: ${videos.reads} for ${ordered.size} rows")
    }

    @Test
    fun `projection retains first matching duplicate and absent episode fallback`() {
        val raw = entry(source = WatchProgressSourceSimklPlayback)
        val missing = raw.copy(episodeNumber = 99, episodeTitle = "Saved title", videoId = "saved-video")
        val film = raw.copy(seasonNumber = null, episodeNumber = null, episodeTitle = "Existing", videoId = "film-video")
        val first = metadata().videos.single()
        val overlay = ProviderProgressMetadataOverlay()
        overlay.put(WatchProgressSource.SIMKL, raw.metadataKey(), metadata().copy(
            videos = listOf(first, first.copy(id = "duplicate", title = "Wrong duplicate")),
        ))

        val projected = overlay.project(WatchProgressSource.SIMKL, listOf(raw, missing, film))

        assertEquals(first.id, projected[0].videoId)
        assertEquals(first.title, projected[0].episodeTitle)
        assertEquals("saved-video", projected[1].videoId)
        assertEquals("Saved title", projected[1].episodeTitle)
        assertEquals("film-video", projected[2].videoId)
        assertEquals("Existing", projected[2].episodeTitle)
    }

    private class CountingVideos(private val delegate: List<MetaVideo>) : AbstractList<MetaVideo>() {
        var reads = 0
        override val size: Int get() = delegate.size
        override fun get(index: Int): MetaVideo {
            reads++
            return delegate[index]
        }
    }

    private fun entry(source: String): WatchProgressEntry = WatchProgressEntry(
        contentType = "series",
        parentMetaId = "tt1234567",
        parentMetaType = "series",
        videoId = "tt1234567:1:2",
        title = "Simkl title",
        poster = "simkl-poster",
        seasonNumber = 1,
        episodeNumber = 2,
        lastPositionMs = 40_000L,
        durationMs = 100_000L,
        lastUpdatedEpochMs = 500L,
        progressPercent = 40f,
        source = source,
        progressKey = "simkl-playback:10",
    )

    private fun metadata(): MetaDetails = MetaDetails(
        id = "tt1234567",
        type = "series",
        name = "Addon title",
        poster = "addon-poster",
        background = "addon-background",
        logo = "addon-logo",
        description = "Show overview",
        videos = listOf(
            MetaVideo(
                id = "tt1234567:1:2",
                title = "Episode title",
                thumbnail = "episode-thumbnail",
                season = 1,
                episode = 2,
                overview = "Episode overview",
            ),
        ),
    )
}

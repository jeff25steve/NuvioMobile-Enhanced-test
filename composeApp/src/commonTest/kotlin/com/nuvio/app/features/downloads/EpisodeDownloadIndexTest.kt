package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class EpisodeDownloadIndexTest {
    private fun item(
        id: String,
        status: DownloadStatus,
        season: Int? = 1,
        episode: Int? = 1,
        videoId: String = "video",
        parentId: String = "show",
        parentType: String = if (season == null) "movie" else "series",
    ) = DownloadItem(
        id = id,
        contentType = if (season == null) "movie" else "series",
        parentMetaId = parentId,
        parentMetaType = parentType,
        videoId = videoId,
        title = id,
        seasonNumber = season,
        episodeNumber = episode,
        streamTitle = "stream",
        providerName = "provider",
        sourceUrl = "https://example.test/video.mkv",
        fileName = "$id.mkv",
        status = status,
        createdAtEpochMs = 0,
        updatedAtEpochMs = 0,
    )

    @Test fun `prefers downloading over queued`() {
        val queued = item("queued", DownloadStatus.Queued)
        val downloading = item("downloading", DownloadStatus.Downloading)
        val index = EpisodeDownloadIndex.build(listOf(queued, downloading), "show", "series")
        assertEquals("downloading", index.find(1, 1)?.id)
    }

    @Test fun `matches by video id`() {
        val download = item("by-id", DownloadStatus.Queued, season = 3, episode = 7, videoId = "target")
        val index = EpisodeDownloadIndex.build(listOf(download), "show", "series")
        assertEquals("by-id", index.find(1, 2, "target")?.id)
    }

    @Test fun `matches by season and episode`() {
        val download = item("by-number", DownloadStatus.Queued, season = 2, episode = 5)
        val index = EpisodeDownloadIndex.build(listOf(download), "show", "series")
        assertEquals("by-number", index.find(2, 5)?.id)
    }

    @Test fun `movie lookup uses two null episode numbers`() {
        val movie = item("movie", DownloadStatus.Queued, season = null, episode = null)
        val index = EpisodeDownloadIndex.build(listOf(movie), "show", "movie")
        assertEquals("movie", index.find(null, null)?.id)
    }
    @Test fun `same id and episode across types cannot select unrelated download`() {
        val series = item("series", DownloadStatus.Queued, parentType = "TV")
        val anime = item("anime", DownloadStatus.Downloading, parentType = "anime")
        val otherTitle = item("other", DownloadStatus.Downloading, parentId = "other", parentType = "series")
        val records = listOf(anime, otherTitle, series)
        assertEquals("series", EpisodeDownloadIndex.build(records, "show", "series").find(1, 1, "video")?.id)
        assertEquals("anime", EpisodeDownloadIndex.build(records, "show", "anime").find(1, 1, "video")?.id)
    }

    @Test fun `movie id video collision cannot select typed series download`() {
        val movie = item("movie", DownloadStatus.Completed, season = null, episode = null)
        val show = item("show", DownloadStatus.Downloading)
        val records = listOf(show, movie)
        assertEquals("movie", EpisodeDownloadIndex.build(records, "show", "film").find(null, null, "video")?.id)
        assertEquals("show", EpisodeDownloadIndex.build(records, "show", "series").find(1, 1, "video")?.id)
    }

    @Test fun `blank parent identity is never guessed from stream type`() {
        val missingId = item("missing-id", DownloadStatus.Completed, parentId = "")
        val missingType = item("missing-type", DownloadStatus.Completed, parentType = "")
        val custom = item("custom", DownloadStatus.Completed, parentType = "custom-type")
        val records = listOf(missingId, missingType, custom)
        assertNull(EpisodeDownloadIndex.build(records, "", "series").find(1, 1, "video"))
        assertNull(EpisodeDownloadIndex.build(records, "show", "").find(1, 1, "video"))
        assertNull(EpisodeDownloadIndex.build(records, "show", "series").find(1, 1, "video"))
        assertEquals("custom", EpisodeDownloadIndex.build(records, " show ", " CUSTOM-TYPE ").find(1, 1, "video")?.id)
    }

    @Test fun `memo key tracks matching identity and status but not progress or unrelated rows`() {
        val item = item("target", DownloadStatus.Downloading)
        val unrelated = item("other", DownloadStatus.Downloading, parentType = "anime")
        val key = episodeDownloadIndexKey(listOf(item, unrelated), "show", "series")
        assertEquals(key, episodeDownloadIndexKey(listOf(item.copy(downloadedBytes = 1, updatedAtEpochMs = 5), unrelated.copy(status = DownloadStatus.Completed)), "show", "series"))
        for (changed in listOf(
            item.copy(videoId = "different"),
            item.copy(seasonNumber = 2),
            item.copy(episodeNumber = 3),
            item.copy(status = DownloadStatus.Completed),
            item.copy(parentMetaId = "different"),
            item.copy(parentMetaType = "anime"),
        )) {
            assertNotEquals(key, episodeDownloadIndexKey(listOf(changed, unrelated), "show", "series"))
        }
        assertEquals(key, episodeDownloadIndexKey(listOf(item.copy(parentMetaType = " TV ", parentMetaId = " show ", videoId = " video "), unrelated), "show", "series"))
        val tie = item.copy(id = "tie")
        assertNotEquals(episodeDownloadIndexKey(listOf(item, tie), "show", "series"),
            episodeDownloadIndexKey(listOf(tie, item), "show", "series"))
    }
}

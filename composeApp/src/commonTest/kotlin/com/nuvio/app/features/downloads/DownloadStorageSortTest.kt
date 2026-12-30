package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadStorageSortTest {
    @Test
    fun originalOrderKeepsGroupedTitlesAndEpisodeOrder() {
        val rows = listOf(
            movie("old-movie", created = 1, total = 90),
            episode("season-two", "show", 2, 1, created = 3, total = 40),
            episode("season-one", "show", 1, 2, created = 2, total = 70),
            movie("new-movie", created = 4, total = 20),
            episode("active", "show", 1, 3, created = 5, total = 500, status = DownloadStatus.Downloading),
        )
        val entries = rows.downloadedEntries()
        assertEquals(listOf("new-movie", "show:show", "old-movie"), entries.map { it.key })
        val show = entries[1] as DownloadedEntry.Show
        assertEquals(listOf("season-one", "season-two"), show.episodes.map { it.id })
        assertEquals(1, show.downloadingCount)
    }

    @Test
    fun largestFirstUsesCompletedShowAggregateAndPreservesRecentTies() {
        val rows = listOf(
            movie("tie-old", created = 1, total = 100),
            movie("small", created = 5, total = 30),
            movie("tie-new", created = 6, total = 100),
            episode("ep-two", "show", 1, 2, created = 2, total = 75),
            episode("ep-one", "show", 1, 1, created = 3, total = 50),
            episode("incomplete", "show", 1, 3, created = 7, total = 900, status = DownloadStatus.Paused),
        )
        val entries = rows.downloadedEntries(DownloadStorageOrder.Largest)
        assertEquals(listOf("show:show", "tie-new", "tie-old", "small"), entries.map { it.key })
        assertEquals(listOf("ep-one", "ep-two"), (entries.first() as DownloadedEntry.Show).episodes.map { it.id })
    }

    @Test
    fun smallestFirstKeepsKnownZeroDistinctFromUnknownAndUsesRecordedBytesFallback() {
        val rows = listOf(
            movie("unknown-new", created = 9, total = null),
            movie("large", created = 7, total = 100),
            movie("fallback", created = 4, total = null, downloaded = 15),
            movie("known-zero", created = 1, total = 0),
            movie("invalid-negative", created = 2, total = -1),
        )
        val entries = rows.downloadedEntries(DownloadStorageOrder.Smallest)
        assertEquals(listOf("known-zero", "fallback", "large", "unknown-new", "invalid-negative"), entries.map { it.key })
    }

    @Test
    fun unknownShowTotalSortsLastInBothDirectionsRatherThanPretendingPartialTotalIsExact() {
        val rows = listOf(
            episode("known-episode", "partial", 1, 1, created = 9, total = 500),
            episode("unknown-episode", "partial", 1, 2, created = 8, total = null),
            movie("largest", created = 2, total = 150),
            movie("smallest", created = 1, total = 10),
        )
        assertEquals(
            listOf("largest", "smallest", "show:partial"),
            rows.downloadedEntries(DownloadStorageOrder.Largest).map { it.key },
        )
        assertEquals(
            listOf("smallest", "largest", "show:partial"),
            rows.downloadedEntries(DownloadStorageOrder.Smallest).map { it.key },
        )
    }

    @Test
    fun overflowingCompletedShowSizeSaturatesInsteadOfWrappingNegative() {
        val rows = listOf(
            movie("large-movie", created = 3, total = Long.MAX_VALUE - 1),
            episode("huge", "show", 1, 1, created = 2, total = Long.MAX_VALUE - 2),
            episode("extra", "show", 1, 2, created = 1, total = 5),
        )
        assertEquals(listOf("show:show", "large-movie"), rows.downloadedEntries(DownloadStorageOrder.Largest).map { it.key })
        assertEquals(listOf("large-movie", "show:show"), rows.downloadedEntries(DownloadStorageOrder.Smallest).map { it.key })
    }

    @Test
    fun recordedSizeForRootLabelsDistinguishesUnknownZeroAndOverflow() {
        val zero = movie("known-zero", created = 1, total = 0)
        val unknown = movie("unknown", created = 2, total = null)
        assertEquals(0L, zero.knownStorageBytes())
        assertEquals<Long?>(null, unknown.knownStorageBytes())
        val huge = listOf(
            episode("huge", "show", 1, 1, created = 2, total = Long.MAX_VALUE),
            episode("extra", "show", 1, 2, created = 1, total = 5),
        ).downloadedEntries().single()
        assertEquals(Long.MAX_VALUE, huge.knownStorageBytes())
        val partial = listOf(
            episode("known", "partial", 1, 1, created = 2, total = 100),
            episode("unknown", "partial", 1, 2, created = 1, total = null),
        ).downloadedEntries().single()
        assertEquals<Long?>(null, partial.knownStorageBytes())
    }

    private fun movie(
        id: String,
        created: Long,
        total: Long?,
        downloaded: Long = 0,
    ) = download(id, id, created, total, downloaded)

    private fun episode(
        id: String,
        showId: String,
        season: Int,
        number: Int,
        created: Long,
        total: Long?,
        status: DownloadStatus = DownloadStatus.Completed,
    ) = download(id, showId, created, total, season = season, episode = number, status = status)

    private fun download(
        id: String,
        parentId: String,
        created: Long,
        total: Long?,
        downloaded: Long = 0,
        season: Int? = null,
        episode: Int? = null,
        status: DownloadStatus = DownloadStatus.Completed,
    ) = DownloadItem(
        id = id, contentType = if (season == null) "movie" else "series",
        parentMetaId = parentId, parentMetaType = if (season == null) "movie" else "series",
        videoId = id, title = parentId, seasonNumber = season, episodeNumber = episode,
        streamTitle = "fixture", providerName = "fixture", fileName = "$id.mp4",
        status = status, totalBytes = total, downloadedBytes = downloaded,
        createdAtEpochMs = created, updatedAtEpochMs = created,
    )
}

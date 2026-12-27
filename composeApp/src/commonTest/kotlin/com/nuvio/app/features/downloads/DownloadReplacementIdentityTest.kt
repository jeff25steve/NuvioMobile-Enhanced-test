package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadReplacementIdentityTest {
    @Test
    fun distinctMediaCannotClaimAnOfflineFileWithTheSameLogicalCoordinates() {
        val movie = item("movie", "movie", null, DownloadStatus.Completed)
        val standaloneShow = item("standalone", "series", null, DownloadStatus.Paused)
        val seriesEpisode = item("series", "series", 2, DownloadStatus.Downloading)
        val animeEpisode = item("anime", "anime", 2, DownloadStatus.Completed)
        val downloads = listOf(movie, standaloneShow, seriesEpisode, animeEpisode)
        assertEquals(standaloneShow, findDownloadReplacement(downloads, standaloneShow.logicalContentKey, "series", parentMetaId = "tmdb:123"))
        assertEquals(movie, findDownloadReplacement(downloads, movie.logicalContentKey, "film", parentMetaId = "tmdb:123"))
        assertEquals(animeEpisode, findDownloadReplacement(downloads, animeEpisode.logicalContentKey, "anime", parentMetaId = "tmdb:123"))
        assertEquals(seriesEpisode, findDownloadReplacement(downloads, seriesEpisode.logicalContentKey, "TV Show", parentMetaId = "tmdb:123"))
        assertNull(findDownloadReplacement(listOf(animeEpisode), seriesEpisode.logicalContentKey, "series", parentMetaId = "tmdb:123"))
    }

    @Test
    fun blankParentTypeCannotAuthorizeReplacementEvenWithKnownStreamContentType() {
        val unknown = item("unknown", "", 2, DownloadStatus.Downloading).copy(contentType = "video")
        val ambiguous = item("ambiguous", "", 2, DownloadStatus.Paused).copy(contentType = "TV")
        val explicit = item("explicit", "TV", 2, DownloadStatus.Paused).copy(contentType = "anime")
        val downloads = listOf(unknown, ambiguous, explicit)
        assertEquals(explicit, findDownloadReplacement(downloads, explicit.logicalContentKey, "series", parentMetaId = "tmdb:123"))
        assertNull(findDownloadReplacement(listOf(unknown, ambiguous), ambiguous.logicalContentKey, "series", parentMetaId = "tmdb:123"))
        assertNull(findDownloadReplacement(downloads, explicit.logicalContentKey, "", parentMetaId = "tmdb:123"))
        assertNull(findDownloadReplacement(downloads, explicit.logicalContentKey, "anime", parentMetaId = "tmdb:123"))
        assertEquals(emptyMap(), batchDownloadStatuses(listOf(unknown, ambiguous), setOf(explicit.logicalContentKey), parentMetaType = "series", parentMetaId = "tmdb:123"))
        assertEquals(mapOf(explicit.logicalContentKey to DownloadStatus.Paused),
            batchDownloadStatuses(downloads, setOf(explicit.logicalContentKey), parentMetaType = "series", parentMetaId = "tmdb:123"))
    }

    @Test
    fun typedBatchAvailabilityIgnoresAnotherTypeAndReturnsItsOwnFirstNonfailedStatus() {
        val unrelated = item("anime", "anime", 2, DownloadStatus.Completed)
        val failed = item("failed", "series", 2, DownloadStatus.Failed)
        val partial = item("partial", "tv", 2, DownloadStatus.Paused)
        val subsequent = item("completed", "series", 2, DownloadStatus.Completed)
        val key = partial.logicalContentKey
        val records = listOf(unrelated, failed, partial, subsequent)
        assertEquals(mapOf(key to DownloadStatus.Paused), batchDownloadStatuses(records, setOf(key), parentMetaType = "series", parentMetaId = "tmdb:123"))
        assertEquals(mapOf(key to DownloadStatus.Completed), batchDownloadStatuses(records, setOf(key), parentMetaType = "anime", parentMetaId = "tmdb:123"))
        assertEquals(emptyMap(), batchDownloadStatuses(listOf(unrelated), setOf(key), parentMetaType = "series", parentMetaId = "tmdb:123"))
        assertEquals(emptyMap(), batchDownloadStatuses(records, setOf(key), parentMetaType = "", parentMetaId = "tmdb:123"))
    }

    @Test
    fun blankParentIdCannotClaimAnotherRecordOrHideAnExplicitRequest() {
        val missing = item("missing", "movie", null, DownloadStatus.Completed).copy(parentMetaId = " ")
        val other = item("other", "movie", null, DownloadStatus.Paused).copy(parentMetaId = "")
        val records = listOf(missing, other)
        assertNull(findDownloadReplacement(records, missing.logicalContentKey, "movie", parentMetaId = " "))
        assertEquals(emptyMap(), batchDownloadStatuses(records, setOf(missing.logicalContentKey), parentMetaType = "movie", parentMetaId = " "))
        assertNull(findDownloadReplacement(records, missing.logicalContentKey, "movie", parentMetaId = "tmdb:123"))
        assertEquals(emptyMap(), batchDownloadStatuses(records, setOf(missing.logicalContentKey), parentMetaType = "movie", parentMetaId = "tmdb:123"))
    }

    @Test
    fun explicitCustomParentTypeKeepsSameTypeReplacementWithoutStreamTypeInference() {
        val record = item("custom", "custom-category", null, DownloadStatus.Paused).copy(contentType = "movie")
        assertEquals(record, findDownloadReplacement(listOf(record), record.logicalContentKey, " CUSTOM-CATEGORY ", parentMetaId = " tmdb:123 "))
        assertNull(findDownloadReplacement(listOf(record), record.logicalContentKey, "movie", parentMetaId = "tmdb:123"))
    }

    private fun item(id: String, type: String, episode: Int?, status: DownloadStatus): DownloadItem =
        DownloadItem(
            id = id, contentType = type, parentMetaId = "tmdb:123", parentMetaType = type,
            videoId = id, title = "Title", seasonNumber = episode?.let { 1 }, episodeNumber = episode,
            streamTitle = "stream", providerName = "provider", fileName = "$id.mkv",
            status = status, createdAtEpochMs = 1L, updatedAtEpochMs = 2L,
        )
}

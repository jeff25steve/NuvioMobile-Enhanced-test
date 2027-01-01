package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadSelectionSizeTest {
    private val movie = DownloadItem(
        id = "one", contentType = "movie", parentMetaId = "movie", parentMetaType = "movie",
        videoId = "one", title = "Movie", streamTitle = "Stream", providerName = "Provider",
        fileName = "one.mp4", status = DownloadStatus.Completed, downloadedBytes = 95,
        totalBytes = 100, createdAtEpochMs = 0, updatedAtEpochMs = 0,
    )

    @Test
    fun countsOnlyBytesAlreadyDownloadedForPartialFiles() {
        val partial = movie.copy(id = "two", status = DownloadStatus.Paused, downloadedBytes = 25)
        assertEquals(125L, selectedDownloadBytes(listOf(movie, partial)))
        assertEquals(25L, selectedDownloadBytes(listOf(partial.copy(status = DownloadStatus.Downloading))))
    }

    @Test
    fun missingTotalsFallBackToProgressWithoutNegativeSizes() {
        assertEquals(95L, selectedDownloadBytes(listOf(movie.copy(totalBytes = null))))
        assertEquals(95L, selectedDownloadBytes(listOf(movie.copy(totalBytes = -1))))
        assertEquals(0L, selectedDownloadBytes(listOf(movie.copy(totalBytes = null, downloadedBytes = -1))))
        assertEquals(0L, selectedDownloadBytes(emptyList()))
    }
}

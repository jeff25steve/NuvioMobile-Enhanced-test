package com.nuvio.app.features.streams

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadedStreamItemFactoryTest {
    @Test
    fun downloadedStreamUsesTheLocalizedProviderLabelSuppliedByTheScreen() {
        val download = DownloadItem(
            id = "download-1",
            contentType = "movie",
            parentMetaId = "tt123",
            parentMetaType = "movie",
            videoId = "tt123",
            title = "Example film",
            streamTitle = "Example film 1080p",
            providerName = "Example provider",
            sourceUrl = "https://example.test/source",
            fileName = "example.mp4",
            status = DownloadStatus.Completed,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        val stream = createDownloadedStreamItem(
            type = "movie",
            downloadedItem = download,
            localUri = "file:///downloads/example.mp4",
            downloadedProviderLabel = "Téléchargé",
        )

        assertEquals("Téléchargé", stream.addonName)
        assertEquals("file:///downloads/example.mp4", stream.url)
        assertEquals("Example film 1080p", stream.name)
    }
}

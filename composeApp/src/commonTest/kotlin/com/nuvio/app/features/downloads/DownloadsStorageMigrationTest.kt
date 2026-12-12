package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamSubtitle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadsStorageMigrationTest {
    @Test
    fun migratesLegacyHeadersOutOfPlaintextQueuePayload() {
        val raw = """{"items":[{"id":"download-1","sourceUrl":"https://media.example.test/movie.mkv?token=url-secret","sourceHeaders":{"Authorization":"Bearer header-secret"},"sourceResponseHeaders":{"Set-Cookie":"session=cookie-secret"},"sourceSubtitles":[{"url":"https://media.example.test/sub.vtt?token=sub-secret","language":"en","headers":{"Authorization":"Bearer sub-header"}}]}]}"""
        val secure = mutableMapOf<String, String>()
        val sanitized = DownloadsCodec.migrateLegacyDownloadSources(raw) { id, value ->
            secure[id] = value
        }
        assertFalse(sanitized.contains("header-secret"))
        assertFalse(sanitized.contains("cookie-secret"))
        assertFalse(sanitized.contains("url-secret"))
        assertFalse(sanitized.contains("sub-secret"))
        assertFalse(sanitized.contains("sub-header"))
        assertTrue(sanitized.contains("download-1"))
        val source = DownloadsCodec.decodeSource(secure["download-1"])
        assertEquals("https://media.example.test/movie.mkv?token=url-secret", source.url)
        assertEquals("Bearer header-secret", source.requestHeaders["Authorization"])
        assertEquals("session=cookie-secret", source.responseHeaders["Set-Cookie"])
        assertEquals("https://media.example.test/sub.vtt?token=sub-secret", source.subtitles.single().url)
    }

    @Test
    fun encodedQueuePayloadNeverPersistsSourceHeaders() {
        val item = DownloadItem(
            id = "download-1",
            contentType = "movie",
            parentMetaId = "movie-1",
            parentMetaType = "movie",
            videoId = "movie-1",
            title = "Example",
            streamTitle = "Example stream",
            providerName = "Media server",
            sourceUrl = "https://media.example.test/file.mkv?token=url-secret",
            sourceHeaders = mapOf("Authorization" to "Bearer header-secret"),
            sourceResponseHeaders = mapOf("Set-Cookie" to "session=cookie-secret"),
            fileName = "example.mkv",
            status = DownloadStatus.Queued,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val encoded = DownloadsCodec.encodeItems(listOf(item))
        assertFalse(encoded.contains("header-secret"))
        assertFalse(encoded.contains("cookie-secret"))
        assertFalse(encoded.contains("url-secret"))
    }

    @Test
    fun downloadItemToStringRedactsSignedUrlAndAuthorizationHeaders() {
        val item = DownloadItem(
            id = "download-1",
            contentType = "movie",
            parentMetaId = "movie-1",
            parentMetaType = "movie",
            videoId = "movie-1",
            title = "Example",
            streamTitle = "Example stream",
            providerName = "Media server",
            sourceUrl = "https://media.example.test/file.mkv?token=url-secret",
            sourceHeaders = mapOf("Authorization" to "Bearer header-secret"),
            sourceResponseHeaders = mapOf("Set-Cookie" to "session=cookie-secret"),
            fileName = "example.mkv",
            status = DownloadStatus.Queued,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val rendered = item.toString()
        assertFalse(rendered.contains("url-secret"))
        assertFalse(rendered.contains("header-secret"))
        assertFalse(rendered.contains("cookie-secret"))
        assertTrue(rendered.contains("sourceHeaderCount=1"))
    }

    @Test
    fun completedDownloadRetainsSubtitleLinksButDropsTransferCredentials() {
        val payload = DownloadsCodec.encodeSource(
            url = "https://media.example.test/file.mkv?token=url-secret",
            requestHeaders = mapOf("Authorization" to "Bearer header-secret"),
            responseHeaders = mapOf("Set-Cookie" to "session=cookie-secret"),
            subtitles = listOf(
                StreamSubtitle(
                    url = "https://media.example.test/sub.vtt?token=sub-secret",
                    language = "en",
                    headers = mapOf("Authorization" to "Bearer subtitle-secret"),
                ),
            ),
        )
        val completed = DownloadsCodec.decodeSource(DownloadsCodec.completedSourcePayload(payload))
        assertEquals("", completed.url)
        assertEquals(emptyMap(), completed.requestHeaders)
        assertEquals(emptyMap(), completed.responseHeaders)
        assertEquals("https://media.example.test/sub.vtt?token=sub-secret", completed.subtitles.single().url)
    }

    @Test
    fun emptySecureHeadersDecodeToEmptyMaps() {
        val decoded = DownloadsCodec.decodeSource(null)
        assertEquals(emptyMap(), decoded.requestHeaders)
        assertEquals(emptyMap(), decoded.responseHeaders)
    }
}

package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadFailurePersistenceTest {
    private val rawFailure = "Unexpected char 0x01 in X-Nuvio-Fixture value: fixture-secret-only"

    private fun item(error: String?) = DownloadItem(
        id = "download-1",
        contentType = "movie",
        parentMetaId = "movie-1",
        parentMetaType = "movie",
        videoId = "movie-1",
        title = "Fixture movie",
        streamTitle = "Fixture stream",
        providerName = "Fixture provider",
        fileName = "fixture.mkv",
        status = DownloadStatus.Failed,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
        errorMessage = error,
    )

    @Test
    fun newQueueEncodingAndDirectDecodeNeverExposeRawFailure() {
        val encoded = DownloadsCodec.encodeItems(listOf(item(rawFailure)))
        assertFalse(encoded.contains("fixture-secret-only"))
        assertNull(DownloadsCodec.decodeItems(encoded).single().errorMessage)
        val legacy = encoded.replace("\"errorMessage\":null", "\"errorMessage\":\"$rawFailure\"")
        assertTrue(legacy.contains("fixture-secret-only"))
        assertNull(DownloadsCodec.decodeItems(legacy).single().errorMessage)
        val status = "Download failed: HTTP 403"
        assertEquals(status, DownloadsCodec.decodeItems(DownloadsCodec.encodeItems(listOf(item(status)))).single().errorMessage)
    }

    @Test
    fun legacyErrorOnlyPayloadIsScrubbedWithoutCreatingCredentialEntry() {
        val raw = """{"items":[{"id":"download-1","errorMessage":"$rawFailure"},{"id":"download-2","errorMessage":"Download failed: HTTP 404"}],"futureField":{"keep":true}}"""
        var secureWrites = 0
        val safe = DownloadsCodec.migrateLegacyDownloadSources(raw) { _, _ -> secureWrites++ }
        assertFalse(safe.contains("fixture-secret-only"))
        assertTrue(safe.contains("Download failed: HTTP 404"))
        assertTrue(safe.contains("\"futureField\":{\"keep\":true}"))
        assertEquals(0, secureWrites)
        assertEquals(safe, DownloadsCodec.migrateLegacyDownloadSources(safe) { _, _ -> error("already sanitized") })
    }

    @Test
    fun errorScrubDoesNotInterfereWithExistingEncryptedSourceMigration() {
        val raw = """{"items":[{"id":"download-1","sourceUrl":"https://example.invalid/path?token=fixture-source","errorMessage":"$rawFailure"}]}"""
        val secure = mutableMapOf<String, String>()
        val safe = DownloadsCodec.migrateLegacyDownloadSources(raw) { id, value -> secure[id] = value }
        assertFalse(safe.contains("fixture-secret-only"))
        assertFalse(safe.contains("fixture-source"))
        assertEquals("https://example.invalid/path?token=fixture-source", DownloadsCodec.decodeSource(secure["download-1"]).url)
    }
}

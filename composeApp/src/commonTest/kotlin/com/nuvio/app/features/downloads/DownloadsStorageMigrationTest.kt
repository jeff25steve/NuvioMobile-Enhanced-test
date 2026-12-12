package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DownloadsStorageMigrationTest {
    @Test
    fun migratesLegacyPayloadOnlyAfterSecureWrite() {
        var secure: String? = null
        var legacy: String? = """{"sourceHeaders":{"Authorization":"Bearer secret"}}"""
        val result = migrateLegacyDownloadsPayload(
            securePayload = null,
            legacyPayload = legacy,
            writeSecure = { secure = it },
            removeLegacy = { legacy = null; true },
        )
        assertEquals(secure, result)
        assertEquals("""{"sourceHeaders":{"Authorization":"Bearer secret"}}""", secure)
        assertNull(legacy)
    }

    @Test
    fun securePayloadWinsAndRemovesAnyLegacyCopy() {
        var legacy: String? = "old-plaintext"
        val result = migrateLegacyDownloadsPayload(
            securePayload = "encrypted-payload",
            legacyPayload = legacy,
            writeSecure = { error("secure value should not be rewritten") },
            removeLegacy = { legacy = null; true },
        )
        assertEquals("encrypted-payload", result)
        assertNull(legacy)
    }

    @Test
    fun failedSecureWriteNeverDeletesLegacyPayload() {
        var legacy: String? = "recoverable-plaintext"
        assertFailsWith<IllegalStateException> {
            migrateLegacyDownloadsPayload(
                securePayload = null,
                legacyPayload = legacy,
                writeSecure = { throw IllegalStateException("keystore unavailable") },
                removeLegacy = { legacy = null; true },
            )
        }
        assertEquals("recoverable-plaintext", legacy)
    }

    @Test
    fun failedLegacyRemovalDoesNotReportMigrationAsComplete() {
        var secure: String? = null
        val legacy = "recoverable-plaintext"
        assertFailsWith<IllegalStateException> {
            migrateLegacyDownloadsPayload(
                securePayload = null,
                legacyPayload = legacy,
                writeSecure = { secure = it },
                removeLegacy = { false },
            )
        }
        assertEquals(legacy, secure)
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
        kotlin.test.assertFalse(rendered.contains("url-secret"))
        kotlin.test.assertFalse(rendered.contains("header-secret"))
        kotlin.test.assertFalse(rendered.contains("cookie-secret"))
        kotlin.test.assertTrue(rendered.contains("sourceHeaderCount=1"))
    }

    @Test
    fun missingPayloadRemainsMissing() {
        val result = migrateLegacyDownloadsPayload(
            securePayload = null,
            legacyPayload = null,
            writeSecure = { error("nothing to migrate") },
            removeLegacy = { error("nothing to remove") },
        )
        assertNull(result)
    }
}

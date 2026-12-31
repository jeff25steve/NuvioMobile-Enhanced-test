package com.nuvio.app.features.downloads

import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidDownloadFailureProjectionTest {
    @get:Rule val serverStorageRule = ServerStorageTestRule()

    @Test
    fun actualInvalidProviderHeaderCannotBecomePersistedOrForwardedErrorText() = runBlocking {
        val dir = Files.createTempDirectory("download-failure-fixture").toFile()
        try {
            val item = downloadItem("https://example.invalid/path").copy(
                sourceHeaders = mapOf("X-Nuvio-Fixture" to "fixture-secret-only\u0001suffix"),
            )
            // Real pinned transport rejects the header before making any request.
            val error = assertFailsWith<IllegalArgumentException> {
                transferAndroidDownload(
                    item, FileDownloadSink(File(dir, "partial")), validator = null,
                    resumeKey = DownloadResumeKey.generate(),
                    onHeaders = { _, _, _ -> error("invalid header must not reach response") },
                    onProgress = { _, _ -> },
                )
            }
            assertTrue(error.message.orEmpty().contains("fixture-secret-only"))
            val safe = projectAndroidDownloadFailure(error)
            assertEquals(DownloadFailureKind.InvalidRequest.message, safe)
            assertEquals(safe, downloadFailureForCallback(safe))
            assertEquals(DownloadFailureKind.Generic.message, downloadFailureForCallback(error.message))
            val store = AndroidDownloadStore(dir)
            val transfer = store.begin(item)
            val failed = assertNotNull(store.update(item.fileName, transfer.generation) {
                it.copy(item = it.item.copy(status = DownloadStatus.Failed, errorMessage = safe))
            })
            assertEquals(safe, failed.item.errorMessage)
            val record = dir.listFiles().orEmpty().single { it.name.endsWith(".json") }
            assertFalse(record.readText().contains("fixture-secret-only"))
            assertEquals(safe, assertNotNull(AndroidDownloadStore(dir).get(item.fileName)).item.errorMessage)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun legacyTransferRecordAndRawUpdateAreScrubbedWithoutChangingGenerationOrStatus() {
        val dir = Files.createTempDirectory("download-legacy-failure-fixture").toFile()
        try {
            val item = downloadItem()
            val store = AndroidDownloadStore(dir)
            val initial = store.begin(item)
            val failed = assertNotNull(store.update(item.fileName, initial.generation) {
                it.copy(item = it.item.copy(status = DownloadStatus.Failed, errorMessage = "https://example.invalid/?token=fixture-only"))
            })
            assertNull(failed.item.errorMessage)
            assertEquals(initial.generation, failed.generation)
            val record = dir.listFiles().orEmpty().single { it.name.endsWith(".json") }
            assertFalse(record.readText().contains("fixture-only"))
            val raw = record.readText().replace("\"errorMessage\":null", "\"errorMessage\":\"https://example.invalid/?token=fixture-only\"")
            assertTrue(raw.contains("fixture-only"))
            record.writeText(raw)
            val restored = assertNotNull(AndroidDownloadStore(dir).get(item.fileName))
            assertEquals(initial.generation, restored.generation)
            assertEquals(DownloadStatus.Failed, restored.item.status)
            assertEquals(item.sourceUrl, restored.item.sourceUrl)
            assertNull(restored.item.errorMessage)
            assertFalse(record.readText().contains("fixture-only"))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun actionableTypedHttpRangeTimeoutAndIoFailuresRemainUseful() {
        assertEquals("Download failed: HTTP 429", projectAndroidDownloadFailure(DownloadHttpException(429)))
        assertEquals(DownloadFailureKind.InvalidRange.message,
            projectAndroidDownloadFailure(InvalidDownloadRangeException("fixture-only", IOException("path-fixture"))))
        assertEquals(DownloadFailureKind.Timeout.message, projectAndroidDownloadFailure(SocketTimeoutException("fixture-only")))
        assertEquals(DownloadFailureKind.Interrupted.message, projectAndroidDownloadFailure(IOException("fixture-only")))
        assertEquals(DownloadFailureKind.Finalize.message, projectAndroidDownloadFailure(IOException(DownloadFailureKind.Finalize.message)))
    }
}

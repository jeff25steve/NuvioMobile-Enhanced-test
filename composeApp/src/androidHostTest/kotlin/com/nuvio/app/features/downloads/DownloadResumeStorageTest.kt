package com.nuvio.app.features.downloads

import android.content.Context
import com.nuvio.app.features.servers.ServerStorage
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadResumeStorageTest {
    @get:Rule val serverStorageRule = ServerStorageTestRule()

    @Test
    fun keyedProofAndValidatorRoundTripButKeyIsOnlyInEncryptedSidecar() {
        val directory = Files.createTempDirectory("download-resume-proof-storage").toFile()
        try {
            val item = downloadItem()
            val store = AndroidDownloadStore(directory)
            val transfer = store.begin(item)
            val key = assertNotNull(transfer.resumeKey)
            val encoded = key.encodeForEncryptedStorage()
            val request = fixtureRequest()
            val fingerprint = key.fingerprint(request)
            store.update(item.fileName, transfer.generation) {
                it.copy(validator = "\"fixture\"", validatorFingerprint = fingerprint,
                    item = it.item.copy(totalBytes = 11L, downloadedBytes = 5L))
            }
            val record = directory.listFiles().orEmpty().single { it.extension == "json" }.readText()
            assertTrue(record.contains(fingerprint))
            assertFalse(record.contains(encoded))
            assertFalse(record.contains("\"resumeKey\""))
            assertFalse(transfer.toString().contains(encoded))
            val storageKey = sourceStorageKey(directory, item.fileName)
            val ciphertext = assertNotNull(RuntimeEnvironment.getApplication()
                .getSharedPreferences("nuvio_servers", Context.MODE_PRIVATE).getString(storageKey, null))
            assertFalse(ciphertext.contains(encoded))
            assertTrue(assertNotNull(ServerStorage.read(storageKey)).contains(encoded))

            val recreated = AndroidDownloadStore(directory)
            val restored = assertNotNull(recreated.get(item.fileName))
            assertEquals("\"fixture\"", restored.validator)
            assertEquals(fingerprint, restored.validatorFingerprint)
            assertEquals(11L, restored.item.totalBytes)
            assertEquals(fingerprint, assertNotNull(restored.resumeKey).fingerprint(request))
            recreated.pauseIfDownloading(item.fileName, restored.generation)
            val resumed = recreated.begin(restored.item)
            assertEquals(fingerprint, resumed.validatorFingerprint)
            assertEquals(fingerprint, assertNotNull(resumed.resumeKey).fingerprint(request))
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun legacyOrMissingKeyCannotAdmitPersistedFingerprintAndGetsNewKeyOnResume() {
        val directory = Files.createTempDirectory("download-resume-proof-legacy").toFile()
        try {
            val item = downloadItem()
            val store = AndroidDownloadStore(directory)
            val transfer = store.begin(item)
            val key = assertNotNull(transfer.resumeKey)
            val fingerprint = key.fingerprint(fixtureRequest())
            store.update(item.fileName, transfer.generation) {
                it.copy(validator = "\"fixture\"", validatorFingerprint = fingerprint)
            }
            val storageKey = sourceStorageKey(directory, item.fileName)
            // Model a pre-key encrypted source sidecar while the ordinary record
            // still contains a digest. A missing key must fail closed.
            val payload = Json.parseToJsonElement(assertNotNull(ServerStorage.read(storageKey))).jsonObject
            ServerStorage.write(storageKey, JsonObject(payload - "resumeKey").toString())

            val recreated = AndroidDownloadStore(directory)
            val restored = assertNotNull(recreated.get(item.fileName))
            assertEquals("\"fixture\"", restored.validator)
            assertNull(restored.validatorFingerprint)
            assertNull(restored.resumeKey)
            assertEquals(item.sourceUrl, restored.item.sourceUrl)
            recreated.pauseIfDownloading(item.fileName, restored.generation)
            val resumed = recreated.begin(restored.item)
            assertNull(resumed.validatorFingerprint)
            assertNotEquals(fingerprint, assertNotNull(resumed.resumeKey).fingerprint(fixtureRequest()))
        } finally { directory.deleteRecursively() }
    }


    @Test
    fun initialKeyReadbackFailureReportsStorageWithoutAdmittingTransfer() {
        val context = RuntimeEnvironment.getApplication()
        val directory = Files.createTempDirectory("download-resume-initial-key-failure").toFile()
        try {
            val item = downloadItem("https://fixture.invalid/media", "initial-key-failure")
                .copy(fileName = "initial-key-failure.mkv")
            // The real encrypted write succeeds; only its proof readback is
            // unavailable. Do not mutate the process-wide host Keystore key.
            val store = AndroidDownloadStore(directory, readResumeKeyProof = { null })
            val scheduler = AndroidDownloadScheduler(context, store)
            val failures = mutableListOf<String>()
            val transfer = scheduler.enqueueOrReportFailure(item) { failures.add(it) }
            assertNull(transfer)
            assertEquals(listOf(DownloadFailureKind.Storage.message), failures)
            assertNull(store.get(item.fileName))
            assertNull(AndroidDownloadStore(directory).get(item.fileName))
            assertTrue(directory.listFiles().orEmpty().none { it.extension == "json" })
        } finally {
            ServerStorage.write(sourceStorageKey(directory, "initial-key-failure.mkv"), null)
            directory.deleteRecursively()
        }
    }

    @Test
    fun legacyKeyReadbackFailureRetiresJobWithoutNetworkOrLosingPartial() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val directory = Files.createTempDirectory("download-resume-legacy-key-failure").toFile()
        MockWebServer().use { server ->
            val item = downloadItem(server.url("/media").toString(), "legacy-key-failure")
                .copy(fileName = "legacy-key-failure.mkv")
            val original = AndroidDownloadStore(directory)
            val begun = original.begin(item)
            val key = assertNotNull(begun.resumeKey)
            original.update(item.fileName, begun.generation) {
                it.copy(validator = "\"fixture\"", validatorFingerprint = key.fingerprint(fixtureRequest()),
                    item = it.item.copy(downloadedBytes = 5L, totalBytes = 11L))
            }
            val storageKey = sourceStorageKey(directory, item.fileName)
            val payload = Json.parseToJsonElement(assertNotNull(ServerStorage.read(storageKey))).jsonObject
            ServerStorage.write(storageKey, JsonObject(payload - "resumeKey").toString())

            val rejectReadback = AtomicBoolean(true)
            val store = AndroidDownloadStore(directory, readResumeKeyProof = { key ->
                if (rejectReadback.get()) null else ServerStorage.read(key)
            })
            val restored = assertNotNull(store.get(item.fileName))
            assertNull(restored.resumeKey)
            assertNull(restored.validatorFingerprint)
            val scheduler = AndroidDownloadScheduler(context, store)
            scheduler.directory.mkdirs()
            val partial = File(scheduler.directory, "${item.fileName}.part")
            partial.writeText("HELLO")
            try {
                // API 34+ JobService calls execute directly and must receive a
                // normal terminal return rather than an uncaught coroutine error.
                assertFalse(scheduler.execute(restored) { error("Unexpected progress") })
                assertEquals(0, server.requestCount)
                assertEquals("HELLO", partial.readText())
                val failed = assertNotNull(store.get(item.fileName))
                assertEquals(DownloadStatus.Failed, failed.item.status)
                assertEquals(DownloadFailureKind.Storage.message, failed.item.errorMessage)
                assertNull(failed.resumeKey)
                assertNull(failed.validatorFingerprint)
                val reopened = assertNotNull(AndroidDownloadStore(directory).get(item.fileName))
                assertEquals(DownloadStatus.Failed, reopened.item.status)
                assertEquals(DownloadFailureKind.Storage.message, reopened.item.errorMessage)
                assertNull(reopened.validatorFingerprint)
                assertEquals(item.sourceUrl, reopened.item.sourceUrl)

                rejectReadback.set(false)
                val resumed = store.begin(failed.item)
                assertNotNull(resumed.resumeKey)
                assertNull(resumed.validatorFingerprint)
                assertNotEquals(failed.generation, resumed.generation)
                assertNull(store.failResumeKeyPersistence(item.fileName, failed.generation))
                assertEquals(resumed.generation, store.get(item.fileName)?.generation)
                assertEquals(DownloadStatus.Downloading, store.get(item.fileName)?.item?.status)
            } finally {
                partial.delete()
                ServerStorage.write(storageKey, null)
                directory.deleteRecursively()
            }
        }
    }


    @Test
    fun keyReadbackFailureDuringHeaderAdmissionCannotWriteResponseBytes() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val directory = Files.createTempDirectory("download-resume-header-key-failure").toFile()
        MockWebServer().use { server ->
            val item = downloadItem(server.url("/media").toString(), "header-key-failure")
                .copy(fileName = "header-key-failure.mkv")
            val storageKey = sourceStorageKey(directory, item.fileName)
            val rejectReadback = AtomicBoolean(false)
            val store = AndroidDownloadStore(directory, readResumeKeyProof = { key ->
                if (rejectReadback.get()) null else ServerStorage.read(key)
            })
            val transfer = store.begin(item)
            val scheduler = AndroidDownloadScheduler(context, store)
            val destination = File(scheduler.directory, item.fileName)
            val partial = File(scheduler.directory, "${item.fileName}.part")
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    // Model a sidecar whose persisted key vanished while a
                    // response was in flight. Its next encrypted write succeeds
                    // but the proof readback is unavailable.
                    val payload = Json.parseToJsonElement(assertNotNull(ServerStorage.read(storageKey))).jsonObject
                    ServerStorage.write(storageKey, JsonObject(payload - "resumeKey").toString())
                    rejectReadback.set(true)
                    return MockResponse().setHeader("ETag", "\"fixture\"").setBody("HELLO WORLD")
                }
            }
            try {
                assertFalse(scheduler.execute(transfer) { error("Response bytes were admitted") })
                assertEquals(1, server.requestCount)
                assertFalse(partial.exists())
                assertFalse(destination.exists())
                val failed = assertNotNull(store.get(item.fileName))
                assertEquals(DownloadStatus.Failed, failed.item.status)
                assertEquals(DownloadFailureKind.Storage.message, failed.item.errorMessage)
                assertNull(failed.validatorFingerprint)
                assertNull(failed.resumeKey)
            } finally {
                destination.delete()
                partial.delete()
                ServerStorage.write(storageKey, null)
                directory.deleteRecursively()
            }
        }
    }

    private fun fixtureRequest(): Request = Request.Builder().url("https://fixture.invalid/media?symbol=a%2Bb")
        .header("Authorization", "fixture-secret").build()

    private fun sourceStorageKey(directory: File, fileName: String): String {
        val identity = directory.absolutePath + "\u0000" + fileName
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        return "android_download_source_v1:" + digest.joinToString("") { "%02x".format(it) }
    }
}

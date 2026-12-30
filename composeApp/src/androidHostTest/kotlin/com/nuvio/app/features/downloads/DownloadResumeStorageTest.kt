package com.nuvio.app.features.downloads

import android.content.Context
import com.nuvio.app.features.servers.ServerStorage
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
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

    private fun fixtureRequest(): Request = Request.Builder().url("https://fixture.invalid/media?symbol=a%2Bb")
        .header("Authorization", "fixture-secret").build()

    private fun sourceStorageKey(directory: File, fileName: String): String {
        val identity = directory.absolutePath + "\u0000" + fileName
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        return "android_download_source_v1:" + digest.joinToString("") { "%02x".format(it) }
    }
}

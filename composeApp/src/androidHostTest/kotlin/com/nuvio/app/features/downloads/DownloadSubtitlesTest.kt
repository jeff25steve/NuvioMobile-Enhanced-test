package com.nuvio.app.features.downloads

import android.content.Context
import android.content.pm.ProviderInfo
import android.os.Bundle
import androidx.core.content.FileProvider
import com.nuvio.app.R
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.player.ExternalPlayerPlaybackRequest
import com.nuvio.app.features.player.PlayerSubtitleCueParser
import com.nuvio.app.features.player.SubtitleFileCache
import com.nuvio.app.features.player.prepareExternalPlayerLaunch
import com.nuvio.app.features.player.SubtitleAddonRequest
import com.nuvio.app.features.player.SubtitleRepository
import com.nuvio.app.features.servers.ServerStorage
import com.nuvio.app.features.streams.StreamSubtitle
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Collections
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadSubtitlesTest {
    @get:Rule val serverStorageRule = ServerStorageTestRule()
    @get:Rule val temporary = TemporaryFolder()

    @org.junit.Before
    fun initializeAddonHttpClient() {
        AddonHttpClientProvider.initialize(RuntimeEnvironment.getApplication())
    }

    @Test
    fun backgroundDownloadSavesAddonAndStreamSubtitlesWithoutBlockingVideoStart(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val paths = Collections.synchronizedList(mutableListOf<String>())
        val playerSubtitles = SubtitleRepository.addonSubtitles.value
        val server = MockWebServer()
        server.start()
        val addonUrl = server.url("/english").toString()
        val frenchUrl = server.url("/french").toString()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path.orEmpty()
                return when (request.path) {
                    "/subtitles/series/tt123%3A1%3A2.json" -> MockResponse().setBody(
                        """{"subtitles":[{"id":"english","url":"$addonUrl","lang":"eng"},{"id":"french","url":"$frenchUrl","lang":"fre"}]}""",
                    )
                    "/english" -> MockResponse().setBody(srt)
                    "/french" -> if (request.getHeader("Authorization") == "Bearer subtitle") {
                        MockResponse().setBody("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nBonjour\n")
                    } else MockResponse().setResponseCode(401)
                    "/video" -> MockResponse().setBody("complete video")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem(server.url("/video").toString()).copy(
            fileName = "offline-episode.mkv",
            contentType = "series",
            videoId = "tt123:1:2",
            subtitleRequests = listOf(SubtitleAddonRequest(
                server.url("/subtitles/series/tt123%3A1%3A2.json").toString(), "opensubtitles", "OpenSubtitles",
            )),
            sourceSubtitles = listOf(
                StreamSubtitle(server.url("/french").toString(), "fr", "French", mapOf("Authorization" to "Bearer subtitle")),
            ),
        )
        try {
            val transfer = scheduler.store.begin(item)
            assertFalse(scheduler.execute(transfer) { })
        } finally {
            server.shutdown()
        }

        val restored = AndroidDownloadScheduler(context).restore(item)
        val uri = assertNotNull(restored.localFileUri)
        val tracks = DownloadSubtitles.localSubtitles(uri)
        assertEquals(DownloadStatus.Completed, restored.status)
        assertEquals(setOf("en", "fr"), tracks.map { it.language }.toSet())
        assertTrue(paths.contains("/video"))
        assertEquals(1, paths.count { it == "/video" })
        assertEquals(1, paths.count { it == "/english" })
        assertEquals(1, paths.count { it == "/french" })
        assertTrue(tracks.single { it.language == "en" }.name.orEmpty().contains("OpenSubtitles"))
        assertEquals(playerSubtitles, SubtitleRepository.addonSubtitles.value)
        tracks.forEach {
            assertTrue(it.url.startsWith("file:"))
            assertTrue(it.headers.isNullOrEmpty())
            assertTrue(PlayerSubtitleCueParser.parse(File(URI(it.url)).readText(), it.url).isNotEmpty())
        }
        assertTrue(tracks.single { it.language == "fr" }.url.endsWith(".vtt"))
        withTimeout(1_000) { DownloadSubtitles.prepare(restored, uri) }
        assertEquals(tracks, DownloadSubtitles.localSubtitles(uri))

        scheduler.remove(item.fileName)
        withTimeout(5_000) {
            while (DownloadSubtitles.localSubtitles(uri).isNotEmpty()) delay(10)
        }
    }

    @Test
    fun unavailableAndInvalidSubtitlesDoNotFailTheVideo(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/valid.srt" -> MockResponse().setBody(srt)
                    "/invalid.srt" -> MockResponse().setBody("<html>Access denied</html>")
                    "/video" -> MockResponse().setBody("video")
                    else -> MockResponse().setResponseCode(503)
                }
            }
            val scheduler = AndroidDownloadScheduler(RuntimeEnvironment.getApplication())
            val item = downloadItem(server.url("/video").toString()).copy(
                fileName = "partial-subtitles.mkv",
                subtitleRequests = listOf(SubtitleAddonRequest(server.url("/failed-addon").toString(), "failed", "Failed addon")),
                sourceSubtitles = listOf("valid", "invalid", "missing").map {
                    StreamSubtitle(server.url("/$it.srt").toString(), "en", it)
                },
            )
            val transfer = scheduler.store.begin(item)
            assertFalse(scheduler.execute(transfer) { })
            val completed = assertNotNull(scheduler.store.get(item.fileName)).item
            assertEquals(DownloadStatus.Completed, completed.status)
            assertEquals(listOf("valid"), DownloadSubtitles.localSubtitles(completed.localFileUri!!).map { it.name })
        }
    }

    @Test
    fun savedSubtitlesFollowVideoDirectoryMovesAndIgnoreMissingFiles(): Unit = runBlocking {
        val oldDirectory = temporary.newFolder("old")
        val video = File(oldDirectory, "movie.mkv")
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(srt))
            val item = downloadItem().copy(sourceSubtitles = listOf(StreamSubtitle(server.url("/sub").toString(), "en")))
            DownloadSubtitles.prepare(item, video.toURI().toString())
        }
        val newDirectory = File(temporary.root, "new")
        assertTrue(oldDirectory.renameTo(newDirectory))
        val movedUri = File(newDirectory, video.name).toURI().toString()
        val track = DownloadSubtitles.localSubtitles(movedUri).single()
        assertEquals(srt, File(URI(track.url)).readText())
        File(URI(track.url)).delete()
        assertTrue(DownloadSubtitles.localSubtitles(movedUri).isEmpty())
    }

    @Test
    fun externalPlayersReceiveReadableLocalSubtitlesWithoutAddonRequests(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val provider = ProviderInfo().apply {
            authority = "${context.packageName}.fileprovider"
            name = FileProvider::class.java.name
            packageName = context.packageName
            applicationInfo = context.applicationInfo
            grantUriPermissions = true
            metaData = Bundle().apply { putInt("android.support.FILE_PROVIDER_PATHS", R.xml.file_paths) }
        }
        shadowOf(context.packageManager).addOrUpdateProvider(provider)
        SubtitleFileCache.initialize(context)
        val uri = File(temporary.newFolder(), "movie.mkv").toURI().toString()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(srt))
            DownloadSubtitles.prepare(
                downloadItem().copy(sourceSubtitles = listOf(StreamSubtitle(server.url("/en.srt").toString(), "en", "English"))),
                uri,
            )
        }
        val permanentTrack = DownloadSubtitles.localSubtitles(uri).single()
        val request = withTimeout(2_000) {
            prepareExternalPlayerLaunch(
                request = ExternalPlayerPlaybackRequest(uri, "Offline movie"),
                type = "movie",
                videoId = "offline",
                forwardSubtitles = true,
                sendSkipSegments = false,
                preferredLanguage = "en",
                secondaryLanguage = null,
                onOverlayMessage = {},
            )
        }
        val forwarded = assertNotNull(request.subtitles).single()
        assertTrue(forwarded.url.startsWith("content://"))
        val cachedSubtitleFiles = File(context.cacheDir, "subtitles").listFiles().orEmpty()
        assertEquals(1, cachedSubtitleFiles.size)
        assertEquals(srt, cachedSubtitleFiles.single().readText())
        SubtitleFileCache.clearCache()
        assertEquals(srt, File(URI(permanentTrack.url)).readText())
    }

    @Test
    fun subtitleSourcesSurviveEncryptedTransferPersistenceAndLegacyDownloadsStillDecode() {
        ServerStorage.initialize(RuntimeEnvironment.getApplication())
        val legacy = downloadItem()
        val item = legacy.copy(
            subtitleRequests = listOf(SubtitleAddonRequest("https://example.com/subtitles/movie/tt1.json", "addon", "Addon")),
            sourceUrl = "https://cdn.example.com/movie.mkv?signature=signed-source-secret",
            sourceHeaders = mapOf("Authorization" to "source-auth-secret", "Cookie" to "source-cookie-secret"),
            sourceResponseHeaders = mapOf("Set-Cookie" to "response-cookie-secret", "X-Playback-Token" to "response-token-secret"),
            sourceSubtitles = listOf(StreamSubtitle("https://example.com/en.srt", "en", headers = mapOf("Authorization" to "subtitle"))),
        )
        val serialized = Json.encodeToString(item)
        val decoded = Json.decodeFromString<DownloadItem>(serialized)
        assertTrue(decoded.subtitleRequests.isEmpty(), "Addon request URLs must not enter ordinary JSON")
        assertTrue(decoded.sourceUrl.isBlank(), "Signed source URLs must not enter ordinary JSON")
        assertTrue(decoded.sourceHeaders.isEmpty(), "Source request headers must not enter ordinary JSON")
        assertTrue(decoded.sourceResponseHeaders.isEmpty(), "Source response headers must not enter ordinary JSON")
        assertTrue(decoded.sourceSubtitles.isEmpty(), "Stream subtitle URLs and headers must not enter ordinary JSON")

        val directory = temporary.newFolder()
        val transfer = AndroidDownloadStore(directory).begin(item)
        val plainRecord = directory.listFiles().orEmpty().single { it.extension == "json" }.readText()
        listOf(
            "Authorization",
            "source-auth-secret",
            "source-cookie-secret",
            "response-cookie-secret",
            "response-token-secret",
            "signature=signed-source-secret",
            "https://cdn.example.com/movie.mkv",
            "https://example.com/subtitles/movie/tt1.json",
            "https://example.com/en.srt",
        ).forEach { secret -> assertFalse(plainRecord.contains(secret), "Plaintext record leaked: $secret") }

        val restored = assertNotNull(AndroidDownloadStore(directory).get(item.fileName)).item
        assertEquals(item.sourceUrl, restored.sourceUrl)
        assertEquals(item.sourceHeaders, restored.sourceHeaders)
        assertEquals(item.sourceResponseHeaders, restored.sourceResponseHeaders)
        assertEquals(item.subtitleRequests, restored.subtitleRequests)
        assertEquals(item.sourceSubtitles, restored.sourceSubtitles)
        AndroidDownloadStore(directory).remove(item.fileName, transfer.generation)

        val decodedLegacy = Json.decodeFromString<DownloadItem>(Json.encodeToString(legacy))
        assertTrue(decodedLegacy.subtitleRequests.isEmpty())
        assertTrue(decodedLegacy.sourceSubtitles.isEmpty())
    }

    @Test
    fun missingOrUnreadableEncryptedSourceSidecarPausesActiveTransfers() {
        val original = downloadItem().copy(
            status = DownloadStatus.Downloading,
            sourceUrl = "https://cdn.example.com/active.mkv?signature=active-secret",
            sourceHeaders = mapOf("Authorization" to "active-auth-secret"),
        )

        for (sidecarState in listOf("missing", "invalid-json", "invalid-ciphertext")) {
            val directory = temporary.newFolder()
            val item = original.copy(fileName = "$sidecarState.mkv")
            AndroidDownloadStore(directory).begin(item)
            val key = sourceStorageKeyForTest(directory, item.fileName)
            when (sidecarState) {
                "missing" -> ServerStorage.write(key, null)
                "invalid-json" -> ServerStorage.write(key, "{invalid encrypted payload JSON")
                "invalid-ciphertext" -> RuntimeEnvironment.getApplication()
                    .getSharedPreferences("nuvio_servers", Context.MODE_PRIVATE)
                    .edit().putString(key, "!").commit()
            }

            val restored = assertNotNull(AndroidDownloadStore(directory).get(item.fileName)).item
            assertEquals(DownloadStatus.Paused, restored.status)
            assertTrue(restored.sourceUrl.isBlank())
            assertTrue(restored.errorMessage.orEmpty().contains("source unavailable", ignoreCase = true))
        }
    }

    private fun sourceStorageKeyForTest(directory: File, fileName: String): String {
        val identity = directory.absolutePath + "\u0000" + fileName
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        val hash = digest.joinToString("") { "%02x".format(it) }
        return "android_download_source_v1:$hash"
    }

    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
}

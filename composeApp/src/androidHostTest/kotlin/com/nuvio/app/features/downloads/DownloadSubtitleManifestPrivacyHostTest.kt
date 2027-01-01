package com.nuvio.app.features.downloads

import android.app.Application
import com.nuvio.app.features.streams.StreamSubtitle
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DownloadSubtitleManifestPrivacyHostTest {
    @get:Rule val temporary = TemporaryFolder()

    private val body = "1\n00:00:00,000 --> 00:00:04,000\nFixture subtitle\n"

    private fun legacy(url: String, complete: Boolean): String =
        """{"complete":$complete,"tracks":[{"sourceUrl":"$url","fileName":"0.srt","language":"en","name":"English fixture"}]}"""

    @Test
    fun actualLocalSubtitleReadRewritesLegacySignedManifestWithoutChangingPlaybackMetadata() {
        val video = File(temporary.newFolder(), "movie.mkv").apply { writeText("fixture") }
        val uri = video.toURI().toString()
        val storage = DownloadSubtitleStorage(uri)
        storage.write("0.srt", body)
        val raw = legacy("https://example.invalid/sub.srt?token=fixture-secret-only", true)
        storage.write("manifest.json", raw)

        val first = DownloadSubtitles.localSubtitles(uri).single()
        assertEquals(storage.localFileUri("0.srt"), first.url)
        assertEquals("en", first.language)
        assertEquals("English fixture", first.name)
        assertEquals(body, storage.read("0.srt"))
        val clean = assertNotNull(storage.read("manifest.json"))
        assertFalse(clean.contains("fixture-secret-only"))
        assertFalse(clean.contains("sourceUrl"))
        assertEquals(first, DownloadSubtitles.localSubtitles(uri).single())
        assertEquals(clean, storage.read("manifest.json"))
    }

    @Test
    fun incompleteLegacyManifestKeepsExactDedupAndDoesNotRefetchSavedSubtitle() = runBlocking {
        MockWebServer().use { server ->
            val video = File(temporary.newFolder(), "movie.mkv").apply { writeText("fixture") }
            val uri = video.toURI().toString()
            val storage = DownloadSubtitleStorage(uri)
            val url = server.url("/sub.srt?token=fixture-secret-only").toString()
            storage.write("0.srt", body)
            storage.write("manifest.json", legacy(url, false))
            // A regression that refetches the saved URL will receive a real local
            // response, rather than hanging or contacting any external service.
            server.enqueue(MockResponse().setBody(body))
            DownloadSubtitles.prepare(
                downloadItem().copy(
                    sourceSubtitles = listOf(StreamSubtitle(url = url, language = "en", name = "English fixture")),
                    subtitleRequests = emptyList(),
                ),
                uri,
            )
            assertEquals(0, server.requestCount)
            val clean = assertNotNull(storage.read("manifest.json"))
            assertFalse(clean.contains("fixture-secret-only"))
            assertFalse(clean.contains("sourceUrl"))
            assertEquals("true", Json.parseToJsonElement(clean).jsonObject.getValue("complete").jsonPrimitive.content)
            assertEquals(storage.localFileUri("0.srt"), DownloadSubtitles.localSubtitles(uri).single().url)
            assertEquals(setOf("0.srt", "manifest.json"), File(video.path + ".subtitles").list().orEmpty().toSet())
        }
    }

    @Test
    fun staleRewriteAfterActualExportMoveOrRemovalCannotRecreateOldStorage() {
        AndroidDownloadExport.initialize(RuntimeEnvironment.getApplication())
        val video = File(temporary.newFolder(), "movie.mkv").apply { writeText("fixture") }
        val source = DownloadSubtitleStorage(video.toURI().toString())
        val content = "content://fixture.invalid/downloads/manifest-${video.parentFile.name}"
        val target = DownloadSubtitleStorage(content)
        try {
            source.write("0.srt", body)
            val raw = legacy("https://example.invalid/sub.srt?token=fixture-secret-only", true)
            source.write("manifest.json", raw)
            val clean = assertNotNull(admitDownloadSubtitleManifest(raw).rewritten)
            AndroidDownloadExport.moveSubtitles(video, content)
            assertNull(source.read("manifest.json"))
            assertEquals(clean, target.read("manifest.json"))
            assertFalse(DownloadSubtitleManifestIo.rewriteIfCurrent(
                source.directoryIdentity, raw, clean, { source.read("manifest.json") }, { source.write("manifest.json", it) },
            ))
            assertFalse(File(source.directoryIdentity).exists())
            target.remove()
            assertFalse(DownloadSubtitleManifestIo.rewriteIfCurrent(
                target.directoryIdentity, clean, clean, { target.read("manifest.json") }, { target.write("manifest.json", it) },
            ))
            assertFalse(File(target.directoryIdentity).exists())

            // An exported record from an old app version may already live at
            // this private content-URI directory. Opening it still returns the
            // established empty subtitle result, but scrubs its legacy URL.
            target.write("manifest.json", raw)
            assertTrue(DownloadSubtitles.localSubtitles(content).isEmpty())
            assertEquals(clean, target.read("manifest.json"))
        } finally {
            source.remove()
            target.remove()
        }
    }
}

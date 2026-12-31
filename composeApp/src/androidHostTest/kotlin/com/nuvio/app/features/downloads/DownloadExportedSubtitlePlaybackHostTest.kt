package com.nuvio.app.features.downloads

import android.app.Application
import java.io.File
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
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DownloadExportedSubtitlePlaybackHostTest {
    @get:Rule val temporary = TemporaryFolder()

    private val body = "1\n00:00:00,000 --> 00:00:04,000\nFixture subtitle\n"

    private fun legacyManifest(): String =
        """{"complete":true,"tracks":[{"sourceUrl":"https://fixture.invalid/sub.srt?token=fixture-only","fileName":"0.srt","language":"en","name":"English fixture"},{"sourceUrl":"https://fixture.invalid/missing.srt","fileName":"1.srt","language":"fr"}]}"""

    @Test
    fun exactCompletedExportPlaysAlreadyDownloadedPrivateSidecarWithoutBroadeningUriRead() {
        AndroidDownloadExport.initialize(RuntimeEnvironment.getApplication())
        val video = File(temporary.newFolder(), "movie.mkv").apply { writeText("fixture") }
        val source = DownloadSubtitleStorage(video.toURI().toString())
        val content = "content://fixture.invalid/downloads/${video.parentFile.name}%2Fmovie.mkv"
        val target = DownloadSubtitleStorage(content)
        try {
            source.write("0.srt", body)
            source.write("manifest.json", legacyManifest())
            AndroidDownloadExport.moveSubtitles(video, content)
            val item = downloadItem().copy(status = DownloadStatus.Completed, localFileUri = content)
            val subtitle = DownloadSubtitles.localSubtitlesForPlayback(item, content, true) { item }.single()
            assertEquals(target.localFileUri("0.srt"), subtitle.url)
            assertEquals("en", subtitle.language)
            assertEquals("English fixture", subtitle.name)
            assertEquals(body, target.read("0.srt"))
            val clean = assertNotNull(target.read("manifest.json"))
            assertFalse(clean.contains("fixture-only"))
            assertFalse(clean.contains("sourceUrl"))
            assertTrue(DownloadSubtitles.localSubtitles(content).isEmpty())
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(item, content, false) {
                error("External playback must not opt in to private exported sidecars")
            }.isEmpty())
        } finally {
            source.remove()
            target.remove()
        }
    }

    @Test
    fun exportedAdmissionRejectsRetiredOwnerReplacementWrongUriAndIncompleteItem() {
        AndroidDownloadExport.initialize(RuntimeEnvironment.getApplication())
        val video = File(temporary.newFolder(), "movie.mkv").apply { writeText("fixture") }
        val content = "content://fixture.invalid/downloads/${video.parentFile.name}%2Fmovie.mkv"
        val storage = DownloadSubtitleStorage(content)
        try {
            storage.write("0.srt", body)
            storage.write("manifest.json", legacyManifest())
            val item = downloadItem().copy(status = DownloadStatus.Completed, localFileUri = content)
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(item, content, true) { null }.isEmpty())
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(item, content, true) { item.copy() }.isEmpty())
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(item, "$content?changed=1", true) { item }.isEmpty())
            val pending = item.copy(status = DownloadStatus.Downloading)
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(pending, content, true) { pending }.isEmpty())
            val remote = item.copy(localFileUri = "https://fixture.invalid/movie.mkv")
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(remote, remote.localFileUri!!, true) { remote }.isEmpty())

            var admissions = 0
            assertTrue(DownloadSubtitles.localSubtitlesForPlayback(item, content, true) {
                if (admissions++ == 0) item else null
            }.isEmpty())
            assertEquals(2, admissions)
            assertEquals(body, storage.read("0.srt"))

            // Retain the pre-existing local file branch; it must not need the
            // newly added exported content admission.
            val fileUri = video.toURI().toString()
            val fileStorage = DownloadSubtitleStorage(fileUri)
            try {
                fileStorage.write("0.srt", body)
                fileStorage.write("manifest.json", legacyManifest())
                assertEquals(fileStorage.localFileUri("0.srt"),
                    DownloadSubtitles.localSubtitlesForPlayback(item, fileUri, true) {
                        error("Generic file playback must remain unchanged")
                    }.single().url)
            } finally { fileStorage.remove() }
        } finally { storage.remove() }
    }
}

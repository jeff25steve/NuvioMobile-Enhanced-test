package com.nuvio.app.features.streams

import android.app.Application
import android.content.Context
import com.nuvio.app.features.profiles.ProfileRepository
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamLinkHashOwnershipTest {
    private val key = StreamLinkCacheRepository.contentKey(type = "movie", videoId = "tt123")
    private val profile get() = ProfileRepository.activeProfileId
    private val url = "https://example.test/a"
    private val headers = mapOf("Authorization" to "opaque")
    private val responseHeaders = mapOf("Content-Type" to "video/mp4")
    private val source get() = StreamHashSource.Direct(url, headers, responseHeaders)

    @Before
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_stream_link_cache", Context.MODE_PRIVATE).edit().clear().commit()
        StreamLinkCacheStorage.initialize(context)
    }

    private fun save(url: String = this.url, headers: Map<String, String> = this.headers, name: String = "A") {
        StreamLinkCacheRepository.save(
            key, url, name, "Test", "addon:test",
            requestHeaders = headers, responseHeaders = responseHeaders,
        )
    }

    @Test
    fun exactCapturedEntryAcceptsOnlyHashAndSize() {
        save()
        val before = assertNotNull(StreamLinkCacheRepository.getValid(key, 60_000L))
        val target = assertNotNull(StreamLinkCacheRepository.captureVideoHashTarget(key, profile, source))
        StreamLinkCacheRepository.updateVideoHash(target, "new-hash", 100L)
        val after = assertNotNull(StreamLinkCacheRepository.getValid(key, 60_000L))
        assertEquals(before.copy(videoHash = "new-hash", videoSize = 100L), after)
    }

    @Test
    fun replacementLinkCannotReceiveOldHash() {
        save()
        val target = assertNotNull(StreamLinkCacheRepository.captureVideoHashTarget(key, profile, source))
        save(url = "https://example.test/b", name = "B")
        StreamLinkCacheRepository.updateVideoHash(target, "old-source-hash", 100L)
        val after = assertNotNull(StreamLinkCacheRepository.getValid(key, 60_000L))
        assertEquals("B", after.streamName)
        assertNull(after.videoHash)
    }

    @Test
    fun sameUrlChangedHeadersCannotBeCapturedOrPatched() {
        save()
        val target = assertNotNull(StreamLinkCacheRepository.captureVideoHashTarget(key, profile, source))
        save(headers = mapOf("Authorization" to "different"))
        assertNull(StreamLinkCacheRepository.captureVideoHashTarget(key, profile, source))
        StreamLinkCacheRepository.updateVideoHash(target, "old-source-hash", 100L)
        assertNull(StreamLinkCacheRepository.getValid(key, 60_000L)?.videoHash)
    }

    @Test
    fun newEntryGenerationWithSameUrlCannotReceiveOldHash() {
        save()
        val target = assertNotNull(StreamLinkCacheRepository.captureVideoHashTarget(key, profile, source))
        save(name = "Later selection")
        StreamLinkCacheRepository.updateVideoHash(target, "old-source-hash", 100L)
        assertNull(StreamLinkCacheRepository.getValid(key, 60_000L)?.videoHash)
    }

    @Test
    fun differentTorrentFilenameCannotBeCapturedWhenIndexUnknown() {
        StreamLinkCacheRepository.save(
            key, "", "Torrent B", "Test", "addon:test",
            infoHash = "torrent-hash", fileIdx = null, filename = "episode-b.mkv",
        )
        assertNull(StreamLinkCacheRepository.captureVideoHashTarget(
            key, profile, StreamHashSource.Torrent("torrent-hash", null, "episode-a.mkv"),
        ))
        val target = assertNotNull(StreamLinkCacheRepository.captureVideoHashTarget(
            key, profile, StreamHashSource.Torrent("torrent-hash", null, "episode-b.mkv"),
        ))
        StreamLinkCacheRepository.updateVideoHash(target, "new-hash", 100L)
        assertEquals("new-hash", StreamLinkCacheRepository.getValid(key, 60_000L)?.videoHash)
    }

    @Test
    fun removedLinkCannotBeRecreatedByLateHash() {
        save()
        val target = assertNotNull(StreamLinkCacheRepository.captureVideoHashTarget(key, profile, source))
        StreamLinkCacheRepository.remove(key)
        StreamLinkCacheRepository.updateVideoHash(target, "old-source-hash", 100L)
        assertNull(StreamLinkCacheRepository.getValid(key, 60_000L))
        assertFalse(target.toString().contains("opaque"))
        assertFalse(source.toString().contains(url))
    }
}

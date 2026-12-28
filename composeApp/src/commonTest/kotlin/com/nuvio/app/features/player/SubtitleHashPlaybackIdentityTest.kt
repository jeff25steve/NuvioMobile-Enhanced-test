package com.nuvio.app.features.player

import com.nuvio.app.features.details.MetadataAccessOwner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubtitleHashPlaybackIdentityTest {
    private val request = SubtitleHashPlaybackIdentity(
        profileId = 1,
        videoId = "episode-1",
        parentMetaId = "show-1",
        contentType = "series",
        season = 1,
        episode = 1,
        sourceUrl = "https://example.test/a",
        hashUrl = "https://example.test/a",
        requestHeaders = mapOf("Authorization" to "opaque"),
        responseHeaders = mapOf("Content-Type" to "video/mp4"),
        sourceIdentity = "source-a",
        torrentFilename = null,
    )

    @Test
    fun `same playback identity accepts asynchronous subtitle hash result`() {
        assertTrue(isSameSubtitleHashPlayback(request, request.copy()))
        assertEquals("series|show-1|s1|e1|episode-1", request.cacheKey())
    }

    @Test
    fun `different episode rejects stale subtitle state update`() {
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(episode = 2)))
    }

    @Test
    fun `different profile rejects stale subtitle state update`() {
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(profileId = 2)))
    }

    @Test
    fun `different video rejects stale subtitle state update`() {
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(videoId = "episode-2")))
    }
    @Test
    fun `same episode alternate source cannot adopt old hash`() {
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(sourceUrl = "https://example.test/b")))
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(hashUrl = "https://example.test/b")))
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(sourceIdentity = "source-b")))
    }

    @Test
    fun `same URL different playback headers cannot adopt old hash`() {
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(requestHeaders = mapOf("Authorization" to "other"))))
        assertFalse(isSameSubtitleHashPlayback(request, request.copy(responseHeaders = mapOf("Content-Type" to "video/webm"))))
    }

    @Test
    fun `same torrent and loopback URL with another filename cannot adopt hash`() {
        val torrent = request.copy(
            sourceUrl = "torrent://hash/-1",
            hashUrl = "http://127.0.0.1/test-stream",
            sourceIdentity = "torrent:hash:-1",
            torrentFilename = "episode-a.mkv",
        )
        assertTrue(isSameSubtitleHashPlayback(torrent, torrent.copy()))
        assertFalse(isSameSubtitleHashPlayback(torrent, torrent.copy(torrentFilename = "episode-b.mkv")))
        assertFalse(isSameSubtitleHashPlayback(torrent, torrent.copy(torrentFilename = null)))
    }

    @Test
    fun `diagnostics do not include source URLs or headers`() {
        assertFalse(request.toString().contains("https://"))
        assertFalse(request.toString().contains("opaque"))
        assertFalse(request.copy(torrentFilename = "private-name.mkv").toString().contains("private-name.mkv"))
    }
    @Test
    fun `revoked account or replaced request cannot publish old hash for the same source`() {
        var accountEpoch = 1
        val owner = MetadataAccessOwner(Any()) { action ->
            if (accountEpoch == 1) { action(); true } else false
        }
        var commits = 0
        fun publish(currentRequest: Boolean) = publishSubtitleHashIfCurrent(
            owner, request, request.profileId, { currentRequest }, { request.copy() },
        ) { commits++; true }
        assertTrue(publish(true))
        assertFalse(publish(false))
        accountEpoch = 2
        assertFalse(publish(true))
        assertEquals(1, commits)
    }

    @Test
    fun `current owner cannot publish different source or profile`() {
        val owner = MetadataAccessOwner(Any()) { action -> action(); true }
        assertFalse(publishSubtitleHashIfCurrent(
            owner, request, request.profileId, { true }, { request.copy(sourceUrl = "https://example.test/b") },
        ) { error("must not publish") })
        assertFalse(publishSubtitleHashIfCurrent(
            owner, request, 2, { true }, { request.copy() },
        ) { error("must not publish") })
    }
}

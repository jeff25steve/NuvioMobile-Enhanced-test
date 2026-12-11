package com.nuvio.app.features.player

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
}

package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.encoding.CompositeDecoder

class StreamLinkCacheRepositoryTest {


    @Test
    fun `clear key material is excluded from persistent cache serialization`() {
        val descriptor = CachedStreamLink.serializer().descriptor

        assertEquals(CompositeDecoder.UNKNOWN_NAME, descriptor.getElementIndex("clearKeys"))
        assertNotEquals(CompositeDecoder.UNKNOWN_NAME, descriptor.getElementIndex("requiresClearKey"))
    }

    @Test
    fun `cache diagnostics redact signed urls headers and clear key material`() {
        val cached = CachedStreamLink(
            url = "https://example.test/video?token=signed-secret",
            streamName = "stream",
            addonName = "addon",
            addonId = "addon-id",
            cachedAtMs = 1L,
            requestHeaders = mapOf("Authorization" to "Bearer header-secret"),
            clearKeys = "kid-secret:key-secret",
            requiresClearKey = true,
        )

        val diagnostic = cached.toString()

        assertFalse(diagnostic.contains("signed-secret"))
        assertFalse(diagnostic.contains("header-secret"))
        assertFalse(diagnostic.contains("kid-secret"))
        assertFalse(diagnostic.contains("key-secret"))
        assertTrue(diagnostic.contains("[REDACTED]"))
    }

    @Test
    fun `fresh cache entry is accepted at exact maximum age boundary`() {
        assertTrue(isCachedStreamLinkFresh(cachedAtMs = 1_000L, nowMs = 2_000L, maxAgeMs = 1_000L))
    }

    @Test
    fun `cache entry older than maximum age is rejected`() {
        assertFalse(isCachedStreamLinkFresh(cachedAtMs = 999L, nowMs = 2_000L, maxAgeMs = 1_000L))
    }

    @Test
    fun `future timestamp is rejected after wall clock moves backwards`() {
        assertFalse(isCachedStreamLinkFresh(cachedAtMs = 2_000L, nowMs = 1_000L, maxAgeMs = 60_000L))
    }

    @Test
    fun `non positive timestamps and age limits are rejected`() {
        assertFalse(isCachedStreamLinkFresh(cachedAtMs = 0L, nowMs = 1_000L, maxAgeMs = 1_000L))
        assertFalse(isCachedStreamLinkFresh(cachedAtMs = 1_000L, nowMs = 1_000L, maxAgeMs = 0L))
    }

    @Test
    fun `movie cache key keeps legacy type and video id shape`() {
        val key = StreamLinkCacheRepository.contentKey(
            type = "movie",
            videoId = "tt123",
        )

        assertEquals("movie|tt123", key)
    }

    @Test
    fun `episode cache key is scoped to parent show and episode`() {
        val firstEpisode = StreamLinkCacheRepository.contentKey(
            type = "series",
            videoId = "video-id",
            parentMetaId = "tt999",
            season = 1,
            episode = 1,
        )
        val secondEpisode = StreamLinkCacheRepository.contentKey(
            type = "series",
            videoId = "video-id",
            parentMetaId = "tt999",
            season = 1,
            episode = 2,
        )

        assertNotEquals(firstEpisode, secondEpisode)
        assertEquals("series|tt999|s1|e1|video-id", firstEpisode)
    }
}

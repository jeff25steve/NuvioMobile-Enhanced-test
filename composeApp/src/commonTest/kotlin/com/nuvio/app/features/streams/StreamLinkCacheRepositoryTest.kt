package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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
        kotlin.test.assertTrue(diagnostic.contains("[REDACTED]"))
    }

    @Test
    fun `stream cache storage keys are isolated by profile`() {
        val firstProfileKey = StreamLinkCacheRepository.scopedStorageKey("movie|tt123", profileId = 1)
        val secondProfileKey = StreamLinkCacheRepository.scopedStorageKey("movie|tt123", profileId = 2)

        assertNotEquals(firstProfileKey, secondProfileKey)
        assertEquals(
            firstProfileKey,
            StreamLinkCacheRepository.scopedStorageKey("movie|tt123", profileId = 1),
        )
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

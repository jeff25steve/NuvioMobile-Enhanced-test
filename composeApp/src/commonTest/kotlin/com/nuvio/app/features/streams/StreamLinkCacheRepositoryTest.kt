package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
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

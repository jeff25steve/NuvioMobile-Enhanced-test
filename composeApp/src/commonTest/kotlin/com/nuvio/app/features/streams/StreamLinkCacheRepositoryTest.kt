package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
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
    fun `video hash update changes only requested metadata and preserves cache lifetime`() {
        val original = CachedStreamLink(
            url = "https://example.test/video?token=signed-secret",
            streamName = "stream",
            addonName = "addon",
            addonId = "addon-id",
            cachedAtMs = 123_456L,
            requestHeaders = mapOf("Authorization" to "Bearer header-secret"),
            responseHeaders = mapOf("Content-Type" to "video/mp4"),
            filename = "episode.mkv",
            videoHash = "old-hash",
            videoSize = 100L,
            infoHash = "torrent-info-hash",
            sources = listOf("source-a", "source-b"),
        )
        val raw = Json.encodeToString(CachedStreamLink.serializer(), original)

        val updatedPayload = StreamLinkCacheRepository.updatedVideoHashPayload(
            raw = raw,
            videoHash = "new-hash",
            videoSize = 250L,
        )

        assertTrue(updatedPayload != null)
        val updated = Json.decodeFromString(CachedStreamLink.serializer(), updatedPayload!!)
        assertEquals("new-hash", updated.videoHash)
        assertEquals(250L, updated.videoSize)
        assertEquals(original.url, updated.url)
        assertEquals(original.cachedAtMs, updated.cachedAtMs)
        assertEquals(original.requestHeaders, updated.requestHeaders)
        assertEquals(original.responseHeaders, updated.responseHeaders)
        assertEquals(original.filename, updated.filename)
        assertEquals(original.infoHash, updated.infoHash)
        assertEquals(original.sources, updated.sources)
    }

    @Test
    fun `video hash update keeps existing metadata when optional values are null`() {
        val original = CachedStreamLink(
            streamName = "stream",
            addonName = "addon",
            addonId = "addon-id",
            cachedAtMs = 123L,
            videoHash = "existing-hash",
            videoSize = 456L,
        )
        val raw = Json.encodeToString(CachedStreamLink.serializer(), original)

        val updatedPayload = StreamLinkCacheRepository.updatedVideoHashPayload(raw, null, null)

        assertTrue(updatedPayload != null)
        val updated = Json.decodeFromString(CachedStreamLink.serializer(), updatedPayload!!)
        assertEquals("existing-hash", updated.videoHash)
        assertEquals(456L, updated.videoSize)
        assertEquals(original.cachedAtMs, updated.cachedAtMs)
    }

    @Test
    fun `video hash update ignores malformed persisted payloads`() {
        assertNull(StreamLinkCacheRepository.updatedVideoHashPayload("not-json", "new-hash", 100L))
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
    @Test
    fun `torrent hash source requires the exact file and never matches a direct URL`() {
        val torrent = CachedStreamLink(
            streamName = "torrent", addonName = "addon", addonId = "id",
            cachedAtMs = 1L, infoHash = "hash", fileIdx = 2, filename = "episode.mkv",
        )
        val source = StreamHashSource.Torrent("HASH", 2, "episode.mkv")
        assertTrue(source.matches(torrent))
        assertFalse(source.matches(torrent.copy(fileIdx = 3)))
        assertFalse(source.matches(torrent.copy(filename = "other.mkv")))
        assertFalse(source.matches(torrent.copy(url = "https://example.test/a")))
    }

    @Test
    fun `torrent hash source rejects different filename when file index is unknown`() {
        val torrent = CachedStreamLink(
            streamName = "torrent", addonName = "addon", addonId = "id",
            cachedAtMs = 1L, infoHash = "hash", fileIdx = null, filename = "episode-a.mkv",
        )
        val source = StreamHashSource.Torrent("hash", null, "episode-a.mkv")
        assertTrue(source.matches(torrent))
        assertFalse(source.matches(torrent.copy(filename = "episode-b.mkv")))
        assertFalse(source.matches(torrent.copy(filename = null)))
        assertFalse(StreamHashSource.Torrent("hash", null, null).matches(torrent.copy(filename = null)))
    }

    @Test
    fun `Usenet hash source requires exact sanitized release and pack coordinates`() {
        val release = CachedStreamLink(
            streamName = "release", addonName = "Usenet", addonId = "builtin:usenet",
            cachedAtMs = 1L, nzbUrl = "https://example.test/nzb/{indexer-key:a}",
            usenetSeason = 1, usenetEpisode = 4,
        )
        val source = StreamHashSource.Usenet(release.nzbUrl!!, release.addonId, 1, 4)
        assertTrue(source.matches(release))
        assertFalse(source.matches(release.copy(usenetEpisode = 5)))
        assertFalse(source.matches(release.copy(nzbUrl = "https://example.test/nzb/other")))
        assertFalse(source.matches(release.copy(addonId = "other")))
    }
}

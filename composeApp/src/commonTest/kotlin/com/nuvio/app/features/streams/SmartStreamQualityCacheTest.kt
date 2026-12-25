package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SmartStreamQualityCacheTest {
    @Test
    fun providerFilenameRefreshChangesQuality() {
        val original = stream("filename")
        val refreshed = original.copy(behaviorHints = StreamBehaviorHints(filename = "Movie.2160p.HDR10.HEVC.mkv"))

        SmartStreamQuality.cached(original)
        assertEquals(SmartStreamQuality.read(refreshed), SmartStreamQuality.cached(refreshed))
        assertEquals(SmartResolution.UHD4K, SmartStreamQuality.cached(refreshed).resolution)
    }

    @Test
    fun structuredProviderRefreshChangesResolutionAndAudioLanguages() {
        val original = stream("parsed").withParsed(StreamClientResolveParsed(resolution = "720p", languages = listOf("fra")))
        val refreshed = original.withParsed(StreamClientResolveParsed(
            resolution = "2160p", codec = "HEVC", quality = "WEB-DL", hdr = listOf("HDR10+"), languages = listOf("eng"),
        ))

        SmartStreamQuality.cached(original)
        assertEquals(SmartStreamQuality.read(refreshed), SmartStreamQuality.cached(refreshed))
        assertEquals(setOf("en"), SmartStreamQuality.cached(refreshed).languages.codes)
    }

    @Test
    fun changingOnlyStructuredLanguagesInvalidatesClassification() {
        val original = stream("languages").withParsed(StreamClientResolveParsed(languages = listOf("fra")))
        val refreshed = original.withParsed(StreamClientResolveParsed(languages = listOf("eng")))

        SmartStreamQuality.cached(original)
        assertEquals(setOf("en"), SmartStreamQuality.cached(refreshed).languages.codes)
    }

    @Test
    fun cachedProviderNameChangesReleaseClassification() {
        val original = stream("cachedName").copy(debridCacheStatus = StreamDebridCacheStatus(
            "provider", "Provider", StreamDebridCacheState.CACHED, cachedName = "Movie.720p",
        ))
        val refreshed = original.copy(debridCacheStatus = original.debridCacheStatus!!.copy(cachedName = "Movie.1080p"))

        SmartStreamQuality.cached(original)
        assertEquals(SmartResolution.FHD1080, SmartStreamQuality.cached(refreshed).resolution)
    }

    @Test
    fun changesInPlayableSourceClassificationDoNotReuseOldInstantStatus() {
        val original = stream("instant")
        val refreshed = original.copy(infoHash = "0123456789012345678901234567890123456789")

        assertEquals(SmartInstant.YES, SmartStreamQuality.cached(original).instant)
        assertEquals(SmartStreamQuality.read(refreshed).instant, SmartStreamQuality.cached(refreshed).instant)
        assertEquals(SmartInstant.UNKNOWN, SmartStreamQuality.cached(refreshed).instant)
    }

    @Test
    fun unchangedClassificationReusesCachedResult() {
        val stream = stream("unchanged").withParsed(StreamClientResolveParsed(resolution = "1080p", languages = listOf("eng")))
        assertSame(SmartStreamQuality.cached(stream), SmartStreamQuality.cached(stream.copy()))
    }

    private fun stream(id: String) = StreamItem(name = "Movie", url = "https://example.com/$id", addonName = "Provider", addonId = "addon:provider")

    private fun StreamItem.withParsed(parsed: StreamClientResolveParsed) = copy(
        clientResolve = StreamClientResolve(stream = StreamClientResolveStream(raw = StreamClientResolveRaw(parsed = parsed))),
    )
}

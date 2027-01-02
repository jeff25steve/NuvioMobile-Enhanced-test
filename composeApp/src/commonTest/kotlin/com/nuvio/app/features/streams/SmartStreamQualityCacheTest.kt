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

    @Test
    fun cacheMissReadsCandidateSourcesOnlyOnce() {
        var reads = 0
        val audio = object : AbstractList<String>() {
            override val size = 1
            override fun get(index: Int): String {
                reads++
                return "DTS-HD"
            }
        }
        val row = stream("single-read").copy(name = "Single-read").withParsed(StreamClientResolveParsed(audio = audio))
        assertEquals(setOf(SmartAudio.DTS_TRUEHD), SmartStreamQuality.cached(row).audio)
        assertEquals(1, reads)
    }

    @Test
    fun qualityMarkersPreservePriorityOverlapsAndAudioOrder() {
        val text = "480p 720p 1080p UHD HDR10+ HLG+ DoVi xvid x264 H.265 AV1 " +
            "AAC DTS-HD DDP5.1 Atmos HDTV WEB-RIP BLU-RAY Remux CAM"
        val info = SmartStreamQuality.read(stream("priority").copy(name = text))
        assertEquals(SmartResolution.UHD4K, info.resolution)
        assertEquals(SmartHdr.DOLBY_VISION, info.hdr)
        assertEquals(SmartCodec.AV1, info.codec)
        assertEquals(SmartSource.REMUX, info.source)
        assertEquals(listOf(SmartAudio.ATMOS, SmartAudio.DOLBY_DIGITAL, SmartAudio.DTS_TRUEHD, SmartAudio.STEREO), info.audio.toList())
        assertEquals(false, info.isLowQuality)
        val web = SmartStreamQuality.read(stream("overlap").copy(name = "CAM WEB RIP"))
        assertEquals(SmartSource.WEBRIP, web.source)
        assertEquals(false, web.isLowQuality) // WEB also matches the WEB-DL exclusion.
    }

    @Test
    fun qualityMarkersRespectAsciiBoundariesAndStructuredFieldJoins() {
        fun info(name: String, parsed: StreamClientResolveParsed = StreamClientResolveParsed()) =
            SmartStreamQuality.read(stream("boundary").copy(name = name).withParsed(parsed))

        val embedded = info("x1080p 4kg hevc1 adts av10 hdr10plusx webcam webbing")
        assertEquals(null, embedded.resolution)
        assertEquals(null, embedded.codec)
        assertEquals(null, embedded.hdr)
        assertEquals(null, embedded.source)
        assertEquals(emptySet(), embedded.audio)
        assertEquals(SmartHdr.HDR10, info("HDR10+extra").hdr)
        assertEquals(SmartHdr.HDR10_PLUS, info("éHDR10+!").hdr)
        assertEquals(SmartHdr.DOLBY_VISION, info("vision", StreamClientResolveParsed(hdr = listOf("dolby"))).hdr)
        assertEquals(SmartCodec.HEVC, info("265", StreamClientResolveParsed(codec = "H")).codec)
        assertEquals(SmartSource.BLURAY, info("ray", StreamClientResolveParsed(quality = "blu")).source)
        assertEquals(setOf(SmartAudio.STEREO), info("AAC2.0").audio)
        assertEquals(emptySet(), info("AAC 7.1").audio)
        assertEquals(setOf(SmartAudio.DOLBY_DIGITAL, SmartAudio.DTS_TRUEHD), info("E-AC-3x True HDX").audio)
    }

    private fun stream(id: String) = StreamItem(name = "Movie", url = "https://example.com/$id", addonName = "Provider", addonId = "addon:provider")

    private fun StreamItem.withParsed(parsed: StreamClientResolveParsed) = copy(
        clientResolve = StreamClientResolve(stream = StreamClientResolveStream(raw = StreamClientResolveRaw(parsed = parsed))),
    )
}

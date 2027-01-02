package com.nuvio.app.features.streams

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal enum class SmartResolution(val lines: Int, val label: String) {
    SD(480, "SD"),
    HD720(720, "720p"),
    FHD1080(1080, "1080p"),
    UHD4K(2160, "4K"),
}

internal enum class SmartHdr(val rank: Int, val label: String) {
    HDR10(1, "HDR10"),
    HDR10_PLUS(2, "HDR10+"),
    HLG(2, "HLG"),
    HLG_PLUS(2, "HLG+"),
    DOLBY_VISION(3, "Dolby Vision");

    /**
     * HDR10+ extends the HDR10 base format. Either format can therefore be decoded
     * and displayed using the other format's compatible base layer, but dynamic
     * HDR10+ metadata is only available when the display reports HDR10+ itself.
     */
    fun isDisplayCompatibleWith(displayFormats: Set<SmartHdr>): Boolean =
        when (this) {
            HDR10, HDR10_PLUS -> HDR10 in displayFormats || HDR10_PLUS in displayFormats
            HLG -> HLG in displayFormats
            HLG_PLUS -> HLG_PLUS in displayFormats
            DOLBY_VISION -> DOLBY_VISION in displayFormats
        }
}

internal enum class SmartCodec(val label: String) {
    HEVC("HEVC"),
    H264("H.264"),
    AV1("AV1"),
    OTHER("Other"),
}

internal enum class SmartAudio(val label: String) {
    ATMOS("Atmos"),
    DOLBY_DIGITAL("DD+ / DD 5.1"),
    DTS_TRUEHD("DTS / TrueHD"),
    STEREO("Stereo"),
}

internal enum class SmartSource(val rank: Int, val label: String) {
    HDTV(1, "HDTV"),
    WEBRIP(2, "WEBRip"),
    WEBDL(3, "WEB-DL"),
    BLURAY(4, "Blu-ray"),
    REMUX(5, "Remux"),
}

internal enum class SmartInstant { YES, NO, UNKNOWN }

internal data class SmartStreamInfo(
    val resolution: SmartResolution?,
    val hdr: SmartHdr?,
    val codec: SmartCodec?,
    val audio: Set<SmartAudio>,
    val source: SmartSource?,
    val sizeBytes: Long?,
    val instant: SmartInstant,
    val isLowQuality: Boolean,
    val languages: SmartStreamLanguages = SmartStreamLanguages(emptySet(), multiAudio = false),
) {
    fun summary(instantLabel: String?): String = listOfNotNull(
        resolution?.label,
        codec?.takeIf { it != SmartCodec.OTHER }?.label,
        hdr?.label,
        instantLabel?.takeIf { instant == SmartInstant.YES },
        languages.codes.takeIf { it.isNotEmpty() }?.joinToString("/") { it.uppercase() },
        sizeBytes?.let(::formatSmartSize),
    ).joinToString(" · ")
}

internal fun formatSmartSize(bytes: Long): String {
    val gb = bytes / 1_000_000_000.0
    return if (gb >= 1.0) {
        val tenths = (gb * 10).toLong()
        "${tenths / 10}.${tenths % 10} GB"
    } else {
        "${(bytes / 1_000_000.0).toLong()} MB"
    }
}

internal object SmartStreamQuality {
    private const val B = "(?<![a-z0-9])"
    private const val E = "(?![a-z0-9])"

    // These release markers are literals with ASCII word boundaries. Visit
    // each possible start once and preserve overlapping hits ("web rip" is
    // also "web"). Priority is independent of the order of hits.
    private enum class Marker(val words: String, val prefix: Boolean = false) {
        UHD("2160p|4k|uhd|3840x2160"),
        FHD("1080p|1080i|fhd|1920x1080"),
        HD("720p|1280x720"),
        SD("480p|576p|360p|sd|dvdrip|dvd"),
        HLG_PLUS("hlg+|hlgplus"),
        HLG("hlg|hlg10"),
        DOLBY_VISION("dv|dovi|dolby vision|dolbyvision"),
        HDR_PLUS("hdr10+|hdr10plus|hdr10p"),
        HDR("hdr10|hdr"),
        HEVC("hevc|x265|h 265|h265"),
        AVC("avc|x264|h 264|h264"),
        AV1("av1"),
        OTHER("vp9|xvid|divx|mpeg2"),
        ATMOS("atmos"),
        DOLBY_DIGITAL("dd|eac3|e ac 3|ac3|dolby digital", prefix = true),
        DTS("dts|truehd|true hd", prefix = true),
        STEREO("2 0|2ch|stereo"),
        SURROUND("5 1|7 1|6ch|8ch"),
        AAC("aac", prefix = true),
        REMUX("remux"),
        BLURAY("bluray|blu ray|bdrip|brrip|bd"),
        WEB_DL("webdl|web"),
        WEB_RIP("webrip|web rip"),
        HDTV("hdtv|pdtv|dsr"),
        LOW_QUALITY("cam|camrip|hdcam|hdts|telesync|hdtc|telecine|scr|screener|dvdscr|r5"),
    }

    private val byInitial = Marker.entries.flatMap { marker ->
        marker.words.split('|').map { it to marker }
    }.groupBy { it.first.first() }
    private val longestWord = byInitial.values.maxOf { words -> words.maxOf { it.first.length } }

    private fun Char.isWordChar(): Boolean = this in 'a'..'z' || this in '0'..'9'

    private class Matches(text: String, limit: Int = text.length) {
        private val hits = BooleanArray(Marker.entries.size)
        operator fun contains(marker: Marker) = hits[marker.ordinal]

        init {
            var index = 0
            while (index < limit) {
                val first = text[index]
                if (!first.isWordChar()) {
                    index++
                    continue
                }
                for ((word, marker) in byInitial[first].orEmpty()) {
                    if (marker in this || !text.startsWith(word, index)) continue
                    val end = index + word.length
                    if (marker.prefix || end == text.length || !text[end].isWordChar()) {
                        hits[marker.ordinal] = true
                    }
                }
                do { index++ } while (index < limit && text[index].isWordChar())
            }
        }
    }

    // The old per-field inputs prepended parsed metadata to the common
    // text. Only recheck starts in that prefix, with enough lookahead for a
    // split phrase and its final boundary ("dolby" + " vision", for example).
    private fun prefixMatches(prefix: String?, text: String): Matches? =
        if (prefix.isNullOrEmpty()) null else Matches(prefix + " " + text.take(longestWord), prefix.length)

    private val instantMarkers = Regex("(\\+]|⚡|${B}(instant|cached)$E)")
    private val notInstantMarkers = Regex("(⬇|⏳|${B}(download|uncached|not cached)$E)")
    private val sizePattern = Regex("(\\d+(?:[.,]\\d+)?)\\s?(tb|gb|gib|mb|mib)$E")
    private val separators = Regex("[._\\-\\[\\]()|/,:]+")

    private const val CACHE_LIMIT = 3000
    private val cache = LinkedHashMap<QualityCacheKey, SmartStreamInfo>()

    private val cacheLock = SynchronizedObject()

    fun cached(stream: StreamItem): SmartStreamInfo {
        val key = cacheKey(stream)
        synchronized(cacheLock) { cache[key] }?.let { return it }
        val info = read(stream, key.candidateSources)
        synchronized(cacheLock) {
            if (cache.size >= CACHE_LIMIT) cache.remove(cache.keys.first())
            cache[key] = info
        }
        return info
    }

    // Key the classification by everything read by the classifier, not playback identity.
    // Providers can refine a filename, parsed metadata or source availability for the
    // same playback link. Structural fields also avoid delimiter collisions.
    private data class QualityCacheKey(
        val candidateSources: List<String?>,
        val badgeNames: List<String>,
        val parsedLanguages: List<String>,
        val videoSize: Long?,
        val cacheState: StreamDebridCacheState?,
        val fallbackInstant: SmartInstant,
    )

    private fun cacheKey(stream: StreamItem): QualityCacheKey = QualityCacheKey(
        candidateSources = StreamBadgeMatcher.candidateSources(stream),
        badgeNames = stream.badges.map { it.name },
        parsedLanguages = stream.clientResolve?.stream?.raw?.parsed?.languages.orEmpty().toList(),
        videoSize = stream.behaviorHints.videoSize,
        cacheState = stream.debridCacheStatus?.state,
        fallbackInstant = fallbackInstant(stream),
    )

    fun read(stream: StreamItem): SmartStreamInfo = read(stream, StreamBadgeMatcher.candidateSources(stream))

    private fun read(stream: StreamItem, sources: List<String?>): SmartStreamInfo {
        val raw = buildList {
            addAll(StreamBadgeMatcher.normalizedCandidates(sources))
            stream.badges.forEach { add(it.name) }
        }.joinToString(" ").lowercase()
        val text = raw.replace(separators, " ")
        val parsed = stream.clientResolve?.stream?.raw?.parsed
        val matches = Matches(text)

        return SmartStreamInfo(
            resolution = matches.readResolution(parsed?.resolution?.lowercase()?.let { Matches(it) }),
            hdr = matches.readHdr(prefixMatches(parsed?.hdr?.joinToString(" ")?.lowercase(), text)),
            codec = matches.readCodec(prefixMatches(parsed?.codec?.lowercase()?.replace('.', ' '), text)),
            audio = matches.readAudio(),
            source = matches.readSource(prefixMatches(parsed?.quality?.lowercase()?.replace('-', ' '), text)),
            sizeBytes = stream.behaviorHints.videoSize?.takeIf { it > 0 } ?: readSize(raw),
            instant = readInstant(stream, raw),
            isLowQuality = Marker.LOW_QUALITY in matches && Marker.WEB_DL !in matches && Marker.BLURAY !in matches,
            languages = SmartLanguageReader.read(raw, text, parsed?.languages.orEmpty()),
        )
    }

    private fun Matches.has(marker: Marker, extra: Matches?) = marker in this || (extra != null && marker in extra)

    private fun Matches.readResolution(extra: Matches?): SmartResolution? = when {
        has(Marker.UHD, extra) -> SmartResolution.UHD4K
        has(Marker.FHD, extra) -> SmartResolution.FHD1080
        has(Marker.HD, extra) -> SmartResolution.HD720
        has(Marker.SD, extra) -> SmartResolution.SD
        else -> null
    }

    private fun Matches.readHdr(extra: Matches?): SmartHdr? = when {
        has(Marker.DOLBY_VISION, extra) -> SmartHdr.DOLBY_VISION
        has(Marker.HDR_PLUS, extra) -> SmartHdr.HDR10_PLUS
        has(Marker.HLG_PLUS, extra) -> SmartHdr.HLG_PLUS
        has(Marker.HLG, extra) -> SmartHdr.HLG
        has(Marker.HDR, extra) -> SmartHdr.HDR10
        else -> null
    }

    internal fun readHdrForTest(value: String): SmartHdr? =
        Matches(value.lowercase().replace(separators, " ")).readHdr(null)

    private fun Matches.readCodec(extra: Matches?): SmartCodec? = when {
        has(Marker.AV1, extra) -> SmartCodec.AV1
        has(Marker.HEVC, extra) -> SmartCodec.HEVC
        has(Marker.AVC, extra) -> SmartCodec.H264
        has(Marker.OTHER, extra) -> SmartCodec.OTHER
        else -> null
    }

    private fun Matches.readAudio(): Set<SmartAudio> = buildSet {
        if (Marker.ATMOS in this@readAudio) add(SmartAudio.ATMOS)
        if (Marker.DOLBY_DIGITAL in this@readAudio) add(SmartAudio.DOLBY_DIGITAL)
        if (Marker.DTS in this@readAudio) add(SmartAudio.DTS_TRUEHD)
        if (Marker.STEREO in this@readAudio || (Marker.AAC in this@readAudio && Marker.SURROUND !in this@readAudio)) {
            add(SmartAudio.STEREO)
        }
    }

    private fun Matches.readSource(extra: Matches?): SmartSource? = when {
        has(Marker.REMUX, extra) -> SmartSource.REMUX
        has(Marker.BLURAY, extra) -> SmartSource.BLURAY
        has(Marker.WEB_RIP, extra) -> SmartSource.WEBRIP
        has(Marker.WEB_DL, extra) -> SmartSource.WEBDL
        has(Marker.HDTV, extra) -> SmartSource.HDTV
        else -> null
    }

    private fun readSize(raw: String): Long? {
        val match = sizePattern.find(raw) ?: return null
        val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2]) {
            "tb" -> 1_000_000_000_000.0
            "gb", "gib" -> 1_000_000_000.0
            else -> 1_000_000.0
        }
        return (number * multiplier).toLong().takeIf { it > 0 }
    }

    private fun readInstant(stream: StreamItem, raw: String): SmartInstant {
        when (stream.debridCacheStatus?.state) {
            StreamDebridCacheState.CACHED -> return SmartInstant.YES
            StreamDebridCacheState.NOT_CACHED -> return SmartInstant.NO
            else -> Unit
        }
        if (notInstantMarkers.containsMatchIn(raw)) return SmartInstant.NO
        if (instantMarkers.containsMatchIn(raw)) return SmartInstant.YES
        return fallbackInstant(stream)
    }

    private fun fallbackInstant(stream: StreamItem): SmartInstant {
        if (!stream.isTorrentStream && stream.playableDirectUrl != null && !stream.shouldOpenExternally) {
            return SmartInstant.YES
        }
        if (stream.needsLocalDebridResolve && !stream.isAddonDebridCandidate) return SmartInstant.NO
        return SmartInstant.UNKNOWN
    }
}

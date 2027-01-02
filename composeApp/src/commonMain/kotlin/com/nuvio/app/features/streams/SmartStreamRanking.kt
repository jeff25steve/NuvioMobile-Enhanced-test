package com.nuvio.app.features.streams

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.math.log2
import kotlin.math.min

internal data class SmartRankedStream(
    val stream: StreamItem,
    val info: SmartStreamInfo,
    val score: Double,
    val index: Int,
)

internal data class SmartAutoPlayRanking(
    val ranked: List<SmartRankedStream>,
    val goodEnough: Boolean,
)

internal sealed interface SmartReason {
    data object Instant : SmartReason
    data object NotInstant : SmartReason
    data class SharpestForScreen(val resolution: String, val lines: Int) : SmartReason
    data class SharpestWithinLimit(val resolution: String) : SmartReason
    data class DecodedByChip(val codec: String) : SmartReason
    data object H264Smooth : SmartReason
    data class HdrShown(val format: String) : SmartReason
    data class EnoughMemory(val memory: String) : SmartReason
    data object KeptTo1080 : SmartReason
    data class PreferredLanguage(val code: String) : SmartReason
    data class SensibleSize(val size: String, val onWifi: Boolean) : SmartReason
}

internal data class SmartPick(
    val stream: StreamItem,
    val info: SmartStreamInfo,
    val reasons: List<SmartReason>,
)

internal data class SmartStreamsResult(
    val listState: StreamsUiState,
    val sortedStreams: List<StreamItem>?,
    val best: SmartPick?,
    val shownCount: Int,
    val totalCount: Int,
    val emptyBecauseOfFilters: Boolean,
)

internal data class SmartTarget(
    val lines: Int,
    val explicitLimit: Int?,
    val sweetLowMbps: Double,
    val sweetHighMbps: Double,
    val saveData: Boolean,
    val languages: List<String> = emptyList(),
)

/**
 * One search, used only by the sequential provider collector. A preview needs
 * only the best row. Comparing group winners in provider order preserves ties.
 * Always use the full ranking for actual playback and retries.
 */
internal class SmartAutoPlayPreview(
    private val rankGroup: (List<StreamItem>, SmartTarget) -> SmartRankedStream?,
) {
    private class Entry(val rows: List<StreamItem>, val winner: SmartRankedStream?)

    private var previousTarget: SmartTarget? = null
    private var previous: Map<String, Entry> = emptyMap()

    fun bestInfo(
        groups: List<AddonStreamGroup>,
        target: SmartTarget,
        insertion: ScraperInsertion? = null,
    ): SmartStreamInfo? {
        val reusable = if (previousTarget == target) previous else emptyMap()
        val next = HashMap<String, Entry>(groups.size)
        var best: SmartRankedStream? = null
        for (group in groups) {
            val rows = group.streams
            if (rows.isEmpty()) continue
            // Duplicate IDs can cost a miss, but never let another list supply the winner.
            val old = reusable[group.addonId]
            val entry = when {
                old != null && old.rows === rows -> old
                old != null && insertion != null && old.rows === insertion.before && rows === insertion.after ->
                    Entry(rows, withInsertion(old.winner, insertion, target))
                else -> Entry(rows, rankGroup(rows, target))
            }
            next[group.addonId] = entry
            val candidate = entry.winner ?: continue
            val current = best
            if (current == null || outranks(candidate, current)) best = candidate
        }
        previousTarget = target
        previous = next
        return best?.info
    }

    private fun withInsertion(
        previous: SmartRankedStream?,
        change: ScraperInsertion,
        target: SmartTarget,
    ): SmartRankedStream? {
        val end = change.start + (change.after.size - change.before.size)
        val added = rankGroup(change.after.subList(change.start, end), target) ?: return previous
        if (previous == null || outranks(added, previous)) return added
        if (outranks(previous, added)) return previous
        // The ranking index counts only selectable rows. Resolve equal scores
        // against the old display order, including any unselectable rows.
        for (i in 0 until change.start) {
            if (change.before[i] === previous.stream) return previous
        }
        return added
    }

    private fun outranks(candidate: SmartRankedStream, current: SmartRankedStream): Boolean {
        val fallback = candidate.info.instant == SmartInstant.NO
        if (fallback != (current.info.instant == SmartInstant.NO)) return !fallback
        // Strict comparison keeps the first provider on a tie, even after reordering.
        return candidate.score.compareTo(current.score) > 0
    }
}

/**
 * A single visible picker, used serially on SmartStreamRanking.dispatcher.
 * Reuse immutable provider lists only while results are still arriving.
 */
internal class SmartPickerCache {
    data class Inputs(
        val settings: SmartStreamSettings,
        val target: SmartTarget,
        val device: SmartDeviceProfile,
        val runtime: Int,
        val debridEnabled: Boolean,
        val selectedFilter: String?,
    )

    class Group(
        val rows: List<StreamItem>,
        val kept: List<StreamItem>,
        val ranked: List<SmartRankedStream>?,
        val best: SmartRankedStream?,
    )

    var inputs: Inputs? = null
    var groups: Map<String, Group> = emptyMap()
}

internal object SmartStreamRanking {
    private const val MAX_PICKER_CACHE_ROWS = 3_000
    private const val BINGE_GROUP_BONUS = 25.0
    private const val HEAVY_4K_MBPS = 40.0

    val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)

    private const val MAX_REASONABLE_RUNTIME_MINUTES = 24 * 60

    fun runtimeSeconds(isEpisode: Boolean, runtimeMinutes: Int? = null): Int =
        runtimeMinutes
            ?.takeIf { it in 1..MAX_REASONABLE_RUNTIME_MINUTES }
            ?.times(60)
            ?: if (isEpisode) 45 * 60 else 120 * 60

    internal fun target(device: SmartDeviceProfile, settings: SmartStreamSettings): SmartTarget {
        val saveData = !device.onWifi && settings.mobileData == SmartMobileData.SAVE_DATA
        val lines = when (settings.resolutionLimit) {
            SmartResolutionLimit.AUTO -> {
                val capable = if (device.memoryTier == SmartMemoryTier.AMPLE) device.maxComfortableLines else 1080
                val aim = min(device.videoLines, capable)
                if (saveData) min(aim, 1080) else aim
            }
            SmartResolutionLimit.P1080 -> 1080
            SmartResolutionLimit.P4K -> 2160
        }
        val explicitLimit = if (settings.resolutionLimit == SmartResolutionLimit.P1080) 1080 else null
        var low: Double
        var high: Double
        when {
            lines <= 800 -> { low = 1.5; high = 5.0 }
            lines <= 1300 -> { low = 4.0; high = 12.0 }
            lines <= 1700 -> { low = 6.0; high = 25.0 }
            else -> { low = 12.0; high = 40.0 }
        }
        if (saveData) {
            low = min(low, 2.5)
            high = min(high, 6.0)
        }
        return SmartTarget(
            lines = lines,
            explicitLimit = explicitLimit,
            sweetLowMbps = low,
            sweetHighMbps = high,
            saveData = saveData,
            languages = runCatching { SmartLanguageReader.preferredLanguages() }.getOrDefault(emptyList()),
        )
    }

    internal fun score(
        info: SmartStreamInfo,
        device: SmartDeviceProfile,
        target: SmartTarget,
        runtimeSeconds: Int,
    ): Double {
        var score = 0.0

        score += when (info.instant) {
            SmartInstant.YES -> 40.0
            SmartInstant.UNKNOWN -> 15.0
            SmartInstant.NO -> 0.0
        }

        val lines = info.resolution?.lines
        score += if (lines == null) {
            15.0
        } else {
            30.0 * min(lines, target.lines).toDouble() / target.lines
        }
        if (target.explicitLimit != null && lines != null && lines > target.explicitLimit) score -= 25.0
        if (lines != null && lines > device.maxComfortableLines) score -= 60.0

        val mbps = info.sizeBytes?.let { it * 8.0 / runtimeSeconds / 1_000_000.0 }
        score += when {
            mbps == null -> 4.0
            mbps < target.sweetLowMbps -> 10.0 * mbps / target.sweetLowMbps
            mbps <= target.sweetHighMbps -> 10.0
            else -> {
                val perDoubling = if (target.saveData) 20.0 else 10.0
                10.0 - min(40.0, perDoubling * log2(mbps / target.sweetHighMbps))
            }
        }

        score += when (info.codec) {
            SmartCodec.AV1 -> when {
                device.screen.av1Hardware -> 6.0
                lines != null && lines >= 2160 -> -50.0
                else -> -30.0
            }
            SmartCodec.HEVC -> if (device.screen.hevcHardware) 6.0 else -30.0
            SmartCodec.H264 -> 4.0
            SmartCodec.OTHER -> -5.0
            null -> 0.0
        }
        // A 4K capability measured for another codec is not evidence this codec can decode 4K.
        // H.264 is checked only when the platform supplied an explicit AVC capability measurement;
        // platforms without that measurement retain their previous aggregate behavior.
        val codec = info.codec
        val hasCodecSpecific4kMeasurement = when (codec) {
            SmartCodec.H264 -> device.screen.h2644k != null
            SmartCodec.HEVC, SmartCodec.AV1 -> true
            else -> false
        }
        if (
            lines != null &&
            lines >= 2160 &&
            codec != null &&
            hasCodecSpecific4kMeasurement &&
            !device.screen.supports4k(codec)
        ) {
            score -= 50.0
        }

        if (info.hdr != null && device.screen.hdr) {
            val hdr10PlusBaseOnly = info.hdr == SmartHdr.HDR10_PLUS &&
                SmartHdr.HDR10 in device.screen.hdrFormats &&
                SmartHdr.HDR10_PLUS !in device.screen.hdrFormats
            when {
                hdr10PlusBaseOnly -> score += 4.0
                info.hdr.isDisplayCompatibleWith(device.screen.hdrFormats) -> {
                    val bonus = 10.0 + 4.0 * info.hdr.rank
                    score += if (target.saveData) bonus / 2 else bonus
                }
                info.hdr == SmartHdr.DOLBY_VISION || info.hdr == SmartHdr.HLG || info.hdr == SmartHdr.HLG_PLUS ->
                    score -= 10.0
                else -> score += 4.0
            }
        }

        if (device.memoryTier != SmartMemoryTier.AMPLE && lines != null && lines >= 2160) {
            val heavy = info.source == SmartSource.REMUX || (mbps != null && mbps > HEAVY_4K_MBPS)
            if (heavy) score -= 20.0
        }

        score += when (info.source) {
            SmartSource.REMUX, SmartSource.BLURAY, SmartSource.WEBDL -> 6.0
            SmartSource.WEBRIP -> 3.0
            SmartSource.HDTV -> 1.0
            null -> 2.0
        }
        score += when {
            SmartAudio.ATMOS in info.audio || SmartAudio.DOLBY_DIGITAL in info.audio -> 3.0
            info.audio.isNotEmpty() -> 1.0
            else -> 0.0
        }

        score += languageScore(info.languages, target.languages)

        if (info.isLowQuality) score -= 100.0
        return score
    }

    internal fun matches(info: SmartStreamInfo, filters: SmartStreamFilters): Boolean {
        if (filters.hideLowQuality && info.isLowQuality) return false
        if (filters.instantOnly && info.instant != SmartInstant.YES) return false
        if (filters.resolutions.isNotEmpty() && info.resolution !in filters.resolutions) return false
        if (filters.hdr.isNotEmpty()) {
            val kind = when (info.hdr) {
                SmartHdr.DOLBY_VISION -> SmartHdrFilter.DOLBY_VISION
                SmartHdr.HDR10, SmartHdr.HDR10_PLUS -> SmartHdrFilter.HDR10
                SmartHdr.HLG, SmartHdr.HLG_PLUS -> SmartHdrFilter.HLG
                null -> SmartHdrFilter.SDR
            }
            if (kind !in filters.hdr) return false
        }
        if (filters.codecs.isNotEmpty() && info.codec !in filters.codecs) return false
        if (filters.audio.isNotEmpty() && filters.audio.none { it in info.audio }) return false
        if (filters.sources.isNotEmpty() && info.source !in filters.sources) return false
        val maxGb = filters.maxSizeGb
        if (maxGb != null) {
            val size = info.sizeBytes ?: return false
            if (size > maxGb * 1_000_000_000L) return false
        }
        return true
    }

    // Kotlin's stable sort preserves current provider order on ties. Indices
    // recorded before another provider arrived may no longer be global offsets.
    private fun sort(ranked: MutableList<SmartRankedStream>, mode: SmartSortMode) = when (mode) {
        SmartSortMode.BEST_MATCH, SmartSortMode.ADDON_ORDER ->
            ranked.sortWith(compareByDescending<SmartRankedStream> { it.score })
        SmartSortMode.HIGHEST_QUALITY -> ranked.sortWith(
            compareByDescending<SmartRankedStream> { it.info.resolution?.lines ?: 0 }
                .thenByDescending { it.info.hdr?.rank ?: 0 }
                .thenByDescending { it.info.source?.rank ?: 0 }
                .thenByDescending { it.info.sizeBytes ?: 0L },
        )
        SmartSortMode.SMALLEST_FILE -> ranked.sortWith(
            compareBy<SmartRankedStream> { it.info.sizeBytes ?: Long.MAX_VALUE }
                .thenByDescending { it.score },
        )
        SmartSortMode.LARGEST_FILE -> ranked.sortWith(
            compareByDescending<SmartRankedStream> { it.info.sizeBytes ?: -1L }
                .thenByDescending { it.score },
        )
    }

    internal fun languageScore(languages: SmartStreamLanguages, preferred: List<String>): Double {
        val primary = preferred.firstOrNull() ?: return 0.0
        val codes = languages.codes
        return when {
            codes.isEmpty() && languages.multiAudio -> 8.0
            codes.isEmpty() && primary == "en" -> 30.0
            primary in codes -> 30.0
            preferred.any { it in codes } -> 20.0
            codes.isNotEmpty() -> -25.0
            else -> 0.0
        }
    }

    private fun preferredMatch(languages: SmartStreamLanguages, preferred: List<String>): String? =
        preferred.firstOrNull { it in languages.codes }

    private fun reasons(info: SmartStreamInfo, device: SmartDeviceProfile, target: SmartTarget): List<SmartReason> = buildList {
        preferredMatch(info.languages, target.languages)?.let { add(SmartReason.PreferredLanguage(it)) }
        when (info.instant) {
            SmartInstant.YES -> add(SmartReason.Instant)
            SmartInstant.NO -> add(SmartReason.NotInstant)
            SmartInstant.UNKNOWN -> Unit
        }
        info.resolution?.let { resolution ->
            if (resolution.lines > target.lines) {
                add(SmartReason.SharpestForScreen(resolution.label, device.videoLines))
            } else {
                add(SmartReason.SharpestWithinLimit(resolution.label))
            }
        }
        when (info.codec) {
            SmartCodec.HEVC -> if (device.screen.hevcHardware) add(SmartReason.DecodedByChip("HEVC"))
            SmartCodec.H264 -> add(SmartReason.H264Smooth)
            SmartCodec.AV1 -> if (device.screen.av1Hardware) add(SmartReason.DecodedByChip("AV1"))
            else -> Unit
        }
        info.hdr?.takeIf { it.isDisplayCompatibleWith(device.screen.hdrFormats) }?.let { hdr ->
            val displayedLabel = if (
                hdr == SmartHdr.HDR10_PLUS &&
                SmartHdr.HDR10 in device.screen.hdrFormats &&
                SmartHdr.HDR10_PLUS !in device.screen.hdrFormats
            ) {
                "HDR10 (base layer)"
            } else {
                hdr.label
            }
            add(SmartReason.HdrShown(displayedLabel))
        }
        if (info.resolution != null && info.resolution.lines >= 2160 && device.memoryTier == SmartMemoryTier.AMPLE) {
            add(SmartReason.EnoughMemory(device.memoryLabel))
        }
        if (device.maxComfortableLines < 2160 || device.memoryTier != SmartMemoryTier.AMPLE) {
            if (info.resolution != null && info.resolution.lines <= 1080) add(SmartReason.KeptTo1080)
        }
        info.sizeBytes?.let { size ->
            add(SmartReason.SensibleSize(formatSmartSize(size), device.onWifi))
        }
    }

    fun rankForAutoPlay(
        streams: List<StreamItem>,
        settings: SmartStreamSettings,
        device: SmartDeviceProfile,
        debridEnabled: Boolean,
        isEpisode: Boolean,
        preferredBingeGroup: String? = null,
        runtimeMinutes: Int? = null,
        bestOnly: Boolean = false,
        target: SmartTarget = SmartStreamRanking.target(device, settings),
        sourcePolicy: SmartAutoPlaySourcePolicy? = null,
    ): SmartAutoPlayRanking {
        val bingeGroup = preferredBingeGroup?.trim()?.takeIf { it.isNotEmpty() }
        val runtime = runtimeSeconds(isEpisode, runtimeMinutes)
        val filters = settings.filters.copy(hideLowQuality = true)
        val ranked = mutableListOf<SmartRankedStream>()
        var selectableCount = 0
        var hasInstantOrUnknown = false
        for (stream in streams) {
            val executable = sourcePolicy?.canPrepare(stream, debridEnabled)
                ?: stream.isSelectableForPlayback(debridEnabled)
            if (!executable) continue
            val index = selectableCount++
            val info = SmartStreamQuality.cached(stream)
            if (!matches(info, filters)) continue
            // Uncached streams are fallbacks only. Discard them before sorting once a match exists.
            if (info.instant == SmartInstant.NO) {
                if (hasInstantOrUnknown) continue
            } else if (!hasInstantOrUnknown) {
                ranked.clear()
                hasInstantOrUnknown = true
            }
            val bonus = if (bingeGroup != null && stream.behaviorHints.bingeGroup == bingeGroup) BINGE_GROUP_BONUS else 0.0
            val value = score(info, device, target, runtime) + bonus
            if (bestOnly && ranked.isNotEmpty()) {
                // Earlier selectable index wins ties, as in the full comparator.
                if (value.compareTo(ranked[0].score) <= 0) continue
                ranked.clear()
            }
            ranked += SmartRankedStream(stream, info, value, index)
        }
        if (ranked.size > 1) {
            ranked.sortWith(compareByDescending<SmartRankedStream> { it.score }.thenBy { it.index })
        }
        val best = ranked.firstOrNull()
        val goodEnough = best != null &&
            best.info.instant == SmartInstant.YES &&
            (best.info.resolution?.lines ?: 0) >= minOf(target.lines, device.maxComfortableLines)
        return SmartAutoPlayRanking(ranked = ranked, goodEnough = goodEnough)
    }

    fun compute(
        listState: StreamsUiState,
        allState: StreamsUiState,
        settings: SmartStreamSettings,
        device: SmartDeviceProfile,
        debridEnabled: Boolean,
        isEpisode: Boolean,
        runtimeMinutes: Int? = null,
        cache: SmartPickerCache? = null,
    ): SmartStreamsResult {
        val runtime = runtimeSeconds(isEpisode, runtimeMinutes)
        val target = target(device, settings)
        val filters = settings.filters
        val ranked = if (settings.sortMode == SmartSortMode.ADDON_ORDER) null else mutableListOf<SmartRankedStream>()
        var top: SmartRankedStream? = null
        fun better(current: SmartRankedStream?, candidate: SmartRankedStream): SmartRankedStream {
            if (current == null) return candidate
            // First wins ties, and low quality is only a fallback.
            val wins = if (current.info.isLowQuality != candidate.info.isLowQuality) current.info.isLowQuality
                else candidate.score.compareTo(current.score) > 0
            return if (wins) candidate else current
        }

        val shared = listState === allState
        val inputs = if (shared && cache != null) {
            SmartPickerCache.Inputs(settings, target, device, runtime, debridEnabled, listState.selectedFilter)
        } else null
        val previous = if (cache != null && inputs != null && cache.inputs == inputs) cache.groups else emptyMap()
        val next = if (inputs != null && listState.isAnyLoading &&
            listState.groups.sumOf { it.streams.size } <= MAX_PICKER_CACHE_ROWS
        ) HashMap<String, SmartPickerCache.Group>(listState.groups.size) else null
        var total = 0
        var shown = 0
        var changed = false
        val filteredGroups = listState.groups.map { group ->
            val selected = listState.selectedFilter == null || listState.selectedFilter == group.addonId
            val rows = group.streams
            if (rows.isEmpty()) return@map group
            if (selected) total += rows.size
            val old = previous[group.addonId]
            val kept: List<StreamItem>
            if (old != null && old.rows === rows) {
                kept = old.kept
                old.ranked?.let { ranked?.addAll(it) }
                old.best?.let { top = better(top, it) }
                next?.put(group.addonId, old)
            } else {
                val start = shown
                var winner: SmartRankedStream? = null
                val matching = rows.filter { stream ->
                    val info = SmartStreamQuality.cached(stream)
                    if (!matches(info, filters)) return@filter false
                    if (selected) {
                        val eligible = shared && stream.isSelectableForPlayback(debridEnabled)
                        if (ranked != null || eligible) {
                            val row = SmartRankedStream(stream, info, score(info, device, target, runtime), ranked?.size ?: start)
                            ranked?.add(row)
                            if (eligible) winner = better(winner, row)
                        }
                    }
                    true
                }
                kept = if (matching.size == rows.size) rows else matching
                winner?.let { top = better(top, it) }
                if (next != null) {
                    val scores = if (selected && ranked != null) ranked.subList(start, ranked.size).toList() else null
                    next[group.addonId] = SmartPickerCache.Group(rows, kept, scores, winner)
                }
            }
            if (selected) shown += kept.size
            if (kept === rows) group else {
                changed = true
                group.copy(streams = kept)
            }
        }
        cache?.inputs = if (next == null) null else inputs
        cache?.groups = next.orEmpty()
        val filteredState = if (changed) listState.copy(groups = filteredGroups) else listState

        // Free-text search narrows only the displayed list, never the provider's Best Match.
        if (!shared) {
            for (group in allState.filteredGroups) {
                for ((index, stream) in group.streams.withIndex()) {
                    if (!stream.isSelectableForPlayback(debridEnabled)) continue
                    val info = SmartStreamQuality.cached(stream)
                    if (matches(info, filters)) {
                        top = better(top, SmartRankedStream(stream, info, score(info, device, target, runtime), index))
                    }
                }
            }
        }
        val best = top?.let { SmartPick(it.stream, it.info, reasons(it.info, device, target)) }
        val sortedStreams = ranked?.let {
            sort(it, settings.sortMode)
            it.map { row -> row.stream }
        }

        return SmartStreamsResult(
            listState = filteredState,
            sortedStreams = sortedStreams,
            best = best,
            shownCount = shown,
            totalCount = total,
            emptyBecauseOfFilters = total > 0 && shown == 0,
        )
    }
}

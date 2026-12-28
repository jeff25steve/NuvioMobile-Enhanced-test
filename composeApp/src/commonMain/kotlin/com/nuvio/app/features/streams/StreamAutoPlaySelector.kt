package com.nuvio.app.features.streams

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.usenet.UsenetPlayback
import com.nuvio.app.features.usenet.UsenetRepository

/**
 * One provider collection owns this order. A response normally changes one
 * group. Keep ranks aligned with the last result, checking identity at every
 * position so a retry, reorder or replacement cannot reuse a stale rank.
 */
internal class StreamGroupOrder(
    installedOrder: List<String>,
    private val preferredGroupIds: Set<String>,
) {
    private class Entry(val group: AddonStreamGroup, val rank: Int)

    private val installedRanks = HashMap<String, Int>(installedOrder.size).apply {
        installedOrder.forEachIndexed { index, name ->
            if (name !in this) this[name] = index
        }
    }
    private val entries = ArrayList<Entry>()

    private fun rank(group: AddonStreamGroup): Int = when {
        group.isLocalDownload -> -3
        group.addonId in preferredGroupIds -> -2
        group.addonId.startsWith("debrid:") ||
            group.streams.any { it.isDirectDebridStream && it.isInstalledAddonStream } -> -1
        else -> installedRanks[group.addonName] ?: Int.MAX_VALUE
    }

    fun order(
        groups: List<AddonStreamGroup>,
        beforeMerge: List<AddonStreamGroup>? = null,
        scraperRows: List<StreamItem>? = null,
    ): List<AddonStreamGroup> {
        if (entries.size != groups.size) entries.clear()
        var ordered = true
        var lastRank = Int.MIN_VALUE
        groups.forEachIndexed { index, group ->
            if (index == entries.size) {
                entries.add(Entry(group, rank(group)))
            } else if (entries[index].group !== group) {
                val old = entries[index]
                // A scraper merge keeps every prior row. Adding no direct
                // add-on stream cannot change that group's priority.
                val samePriority = beforeMerge?.getOrNull(index) === old.group &&
                    scraperRows != null &&
                    group.addonId == old.group.addonId && group.addonName == old.group.addonName &&
                    group.streams.size == old.group.streams.size + scraperRows.size &&
                    scraperRows.none { it.isDirectDebridStream && it.isInstalledAddonStream }
                entries[index] = Entry(group, if (samePriority) old.rank else rank(group))
            }
            val rank = entries[index].rank
            if (rank < lastRank) ordered = false
            lastRank = rank
        }
        if (ordered) return groups
        // Stable sort preserves current provider order within each priority.
        entries.sortBy { it.rank }
        return entries.map { it.group }
    }
}

object StreamAutoPlaySelector {

    fun orderAddonStreams(
        groups: List<AddonStreamGroup>,
        installedOrder: List<String>,
        preferredGroupIds: Set<String> = emptySet(),
    ): List<AddonStreamGroup> = StreamGroupOrder(installedOrder, preferredGroupIds).order(groups)

    fun selectAutoPlayStream(
        streams: List<StreamItem>,
        mode: StreamAutoPlayMode,
        regexPattern: String,
        source: StreamAutoPlaySource,
        installedAddonNames: Set<String>,
        installedAddonIds: Set<String> = emptySet(),
        selectedAddons: Set<String>,
        selectedPlugins: Set<String>,
        preferredBingeGroup: String? = null,
        preferBingeGroupInSelection: Boolean = false,
        bingeGroupOnly: Boolean = false,
        debridEnabled: Boolean = true,
        activeResolverProviderId: String? = null,
    ): StreamItem? =
        if (streams.isEmpty()) null else evaluateAutoPlay(
            firstOnly = true,
            streams = streams.asSequence(),
            mode = mode,
            regexPattern = regexPattern,
            source = source,
            installedAddonNames = installedAddonNames,
            installedAddonIds = installedAddonIds,
            selectedAddons = selectedAddons,
            selectedPlugins = selectedPlugins,
            preferredBingeGroup = preferredBingeGroup,
            preferBingeGroupInSelection = preferBingeGroupInSelection,
            bingeGroupOnly = bingeGroupOnly,
            debridEnabled = debridEnabled,
            activeResolverProviderId = activeResolverProviderId,
        ).stream

    fun evaluateAutoPlayStream(
        streams: List<StreamItem>,
        mode: StreamAutoPlayMode,
        regexPattern: String,
        source: StreamAutoPlaySource,
        installedAddonNames: Set<String>,
        installedAddonIds: Set<String> = emptySet(),
        selectedAddons: Set<String>,
        selectedPlugins: Set<String>,
        preferredBingeGroup: String? = null,
        preferBingeGroupInSelection: Boolean = false,
        bingeGroupOnly: Boolean = false,
        debridEnabled: Boolean = true,
        activeResolverProviderId: String? = null,
    ): StreamAutoPlayEvaluation = evaluateAutoPlay(
        firstOnly = false,
        streams = streams.asSequence(),
        mode = mode,
        regexPattern = regexPattern,
        source = source,
        installedAddonNames = installedAddonNames,
        installedAddonIds = installedAddonIds,
        selectedAddons = selectedAddons,
        selectedPlugins = selectedPlugins,
        preferredBingeGroup = preferredBingeGroup,
        preferBingeGroupInSelection = preferBingeGroupInSelection,
        bingeGroupOnly = bingeGroupOnly,
        debridEnabled = debridEnabled,
        activeResolverProviderId = activeResolverProviderId,
    )

    internal fun evaluateAutoPlay(
        firstOnly: Boolean,
        streams: Sequence<StreamItem>,
        mode: StreamAutoPlayMode,
        regexPattern: String,
        source: StreamAutoPlaySource,
        installedAddonNames: Set<String>,
        installedAddonIds: Set<String>,
        selectedAddons: Set<String>,
        selectedPlugins: Set<String>,
        preferredBingeGroup: String?,
        preferBingeGroupInSelection: Boolean,
        bingeGroupOnly: Boolean,
        debridEnabled: Boolean,
        activeResolverProviderId: String?,
    ): StreamAutoPlayEvaluation {
        if (mode == StreamAutoPlayMode.MANUAL && !bingeGroupOnly) {
            return StreamAutoPlayEvaluation()
        }

        val targetBingeGroup = preferredBingeGroup?.trim().orEmpty()
        val preferGroup = preferBingeGroupInSelection && targetBingeGroup.isNotEmpty()
        if (bingeGroupOnly && !preferGroup) return StreamAutoPlayEvaluation()

        val admitted = streams.filter { stream ->
            if (bingeGroupOnly && stream.behaviorHints.bingeGroup != targetBingeGroup) return@filter false
            val isInSource = when (source) {
                StreamAutoPlaySource.ALL_SOURCES -> true
                StreamAutoPlaySource.INSTALLED_ADDONS_ONLY ->
                    stream.serverTarget != null || stream.addonName in installedAddonNames || stream.addonId in installedAddonIds
                StreamAutoPlaySource.ENABLED_PLUGINS_ONLY ->
                    stream.addonName !in installedAddonNames && stream.addonId !in installedAddonIds
            }
            if (!isInSource) {
                false
            } else if (stream.serverTarget != null) {
                true
            } else if (stream.addonName in installedAddonNames || stream.addonId in installedAddonIds) {
                selectedAddons.isEmpty() || stream.addonName in selectedAddons
            } else {
                selectedPlugins.isEmpty() || stream.addonName in selectedPlugins
            }
        }
        // Only a ready match wins. Remember a pending match without consuming
        // the remaining providers once a winner has been found.
        if (bingeGroupOnly) {
            var pending = false
            for (stream in admitted) {
                if (stream.isAutoPlayable(debridEnabled, activeResolverProviderId)) {
                    return StreamAutoPlayEvaluation(stream = stream, readyStreams = listOf(stream))
                }
                if (!firstOnly && !pending) {
                    pending = stream.isPendingDebridAutoPlay(debridEnabled, activeResolverProviderId)
                }
            }
            return StreamAutoPlayEvaluation(hasPendingDebridCandidate = pending)
        }

        // The full evaluator may need to revisit all candidates (including pending ones).
        // Selection-only consumers need no intermediate source list or fallback queue.
        val materialized = if (firstOnly) null else admitted.toList()
        if (materialized?.isEmpty() == true) return StreamAutoPlayEvaluation()
        val candidateStreams = materialized?.asSequence() ?: admitted

        val preferredStream = if (preferGroup) {
            candidateStreams.firstOrNull { stream ->
                stream.behaviorHints.bingeGroup == targetBingeGroup &&
                    stream.isAutoPlayable(debridEnabled, activeResolverProviderId)
            }
        } else {
            null
        }
        val matchingStreams = when (mode) {
            StreamAutoPlayMode.MANUAL -> emptySequence()
            StreamAutoPlayMode.FIRST_STREAM -> candidateStreams
            StreamAutoPlayMode.REGEX_MATCH -> {
                val pattern = regexPattern.trim()

                val userRegex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
                    ?: return StreamAutoPlayEvaluation()

                val exclusionMatches = Regex("\\(\\?![^)]*?\\(([^)]+)\\)").findAll(pattern)

                val exclusionWords = exclusionMatches
                    .flatMap { match -> match.groupValues[1].split("|") }
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .toList()

                val excludeRegex = if (exclusionWords.isNotEmpty()) {
                    Regex(
                        "\\b(${exclusionWords.joinToString("|") { Regex.escape(it) }})\\b",
                        RegexOption.IGNORE_CASE,
                    )
                } else null

                candidateStreams.filter { stream ->
                    val url = stream.playableDirectUrl.orEmpty()

                    val searchableText = buildString {
                        append(stream.addonName).append(' ')
                        append(stream.name.orEmpty()).append(' ')
                        append(stream.streamLabel).append(' ')
                        append(stream.description.orEmpty()).append(' ')
                        append(url)
                    }

                    if (!userRegex.containsMatchIn(searchableText)) return@filter false

                    if (excludeRegex != null && excludeRegex.containsMatchIn(searchableText)) {
                        return@filter false
                    }

                    true
                }
            }
        }
        if (firstOnly) {
            // Prepare the regex above even when a preferred stream exists, retaining the
            // existing invalid-pattern rejection. Only the selected ready stream is needed.
            val selected = preferredStream ?: matchingStreams.firstOrNull {
                it.isAutoPlayable(debridEnabled, activeResolverProviderId)
            }
            return StreamAutoPlayEvaluation(stream = selected, readyStreams = selected?.let(::listOf).orEmpty())
        }

        val matches = if (mode == StreamAutoPlayMode.FIRST_STREAM) {
            checkNotNull(materialized)
        } else {
            matchingStreams.toList()
        }
        if (matches.isEmpty() && preferredStream == null) return StreamAutoPlayEvaluation()
        val readyStreams = ArrayList<StreamItem>()
        preferredStream?.let(readyStreams::add)
        for (stream in matches) {
            if (
                stream.isAutoPlayable(debridEnabled, activeResolverProviderId) &&
                stream != preferredStream
            ) {
                readyStreams.add(stream)
            }
        }
        val selected = readyStreams.firstOrNull()
        if (selected != null) {
            return StreamAutoPlayEvaluation(
                stream = selected,
                readyStreams = readyStreams,
            )
        }

        return StreamAutoPlayEvaluation(
            readyStreams = readyStreams,
            hasPendingDebridCandidate = matches.any {
                it.isPendingDebridAutoPlay(debridEnabled, activeResolverProviderId)
            },
        )
    }

    private fun StreamItem.isAutoPlayable(
        debridEnabled: Boolean,
        activeResolverProviderId: String?,
    ): Boolean =
        playableDirectUrl != null ||
            serverTarget != null ||
            (
                AppFeaturePolicy.p2pEnabled &&
                    needsLocalDebridResolve &&
                    p2pInfoHash != null &&
                    !isPendingDebridAutoPlay(debridEnabled, activeResolverProviderId)
            ) ||
            (isUsenet && UsenetRepository.isSupported && !UsenetPlayback.isMarkedUnavailable(this)) ||
            (isUsenet && UsenetRepository.isSupported && !UsenetPlayback.isMarkedUnavailable(this)) ||
            (debridEnabled && isAddonDebridCandidate && isReadyDebridAutoPlay(activeResolverProviderId))

    private fun StreamItem.isReadyDebridAutoPlay(activeResolverProviderId: String?): Boolean =
        when {
            isDirectDebridStream -> clientResolve?.service.matchesResolver(activeResolverProviderId)
            isCachedDebridTorrentStream -> debridCacheStatus?.providerId.matchesResolver(activeResolverProviderId)
            else -> false
        }

    private fun StreamItem.isPendingDebridAutoPlay(
        debridEnabled: Boolean,
        activeResolverProviderId: String?,
    ): Boolean {
        if (!debridEnabled || !isInstalledAddonStream || !needsLocalDebridResolve) return false
        if (!debridCacheStatus?.providerId.matchesResolver(activeResolverProviderId)) return false
        val state = debridCacheStatus?.state
        return state == null || state == StreamDebridCacheState.CHECKING
    }

    private fun String?.matchesResolver(activeResolverProviderId: String?): Boolean {
        val active = activeResolverProviderId?.trim().orEmpty()
        return active.isBlank() || this == null || equals(active, ignoreCase = true)
    }
}

data class StreamAutoPlayEvaluation(
    val stream: StreamItem? = null,
    val readyStreams: List<StreamItem> = emptyList(),
    val hasPendingDebridCandidate: Boolean = false,
)

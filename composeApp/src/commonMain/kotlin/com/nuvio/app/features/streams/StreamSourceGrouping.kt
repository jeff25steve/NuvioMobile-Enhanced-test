package com.nuvio.app.features.streams

internal data class StreamSourceGroups(
    val streamsBySource: Map<String, List<StreamItem>>,
    val sortedSourceNames: List<String>,
)

internal fun groupStreamItemsBySource(streams: List<StreamItem>): StreamSourceGroups {
    fun source(stream: StreamItem) = stream.sourceName?.takeIf { it.isNotBlank() } ?: stream.addonName
    if (streams.isEmpty()) return StreamSourceGroups(emptyMap(), emptyList())
    val first = source(streams.first())
    if (streams.all { source(it) == first }) {
        return StreamSourceGroups(mapOf(first to streams), listOf(first))
    }
    val streamsBySource = streams.groupBy(::source)
    return StreamSourceGroups(
        streamsBySource = streamsBySource,
        sortedSourceNames = streamsBySource.keys.sortedBy { it.lowercase() },
    )
}

internal data class StreamListSection(
    val group: AddonStreamGroup,
    val pinRank: Int? = null,
    val sources: StreamSourceGroups = groupStreamItemsBySource(group.streams),
)

internal data class PinnedFirstStreamGroups(
    val pinnedGroups: List<StreamListSection>,
    val remainingGroups: List<StreamListSection>,
)

/**
 * Owned by one stream list. Keep only the previous snapshot, and reuse a provider's
 * sections only when the exact immutable group and the ordered pins are unchanged.
 * The section carries its own source buckets so a reorder cannot separate the two.
 */
internal class PinnedStreamGroupingCache {
    private class Provider(val group: AddonStreamGroup, val sections: List<StreamListSection>)

    private var previous: Map<String, Provider> = emptyMap()
    private var sourceGroups: List<AddonStreamGroup>? = null
    private var pins: List<String> = emptyList()
    private val empty = PinnedFirstStreamGroups(emptyList(), emptyList())
    private var cached = empty
    private var ranks: Map<String, Int> = emptyMap()

    fun get(
        groups: List<AddonStreamGroup>,
        pinnedSourceIds: List<String>,
        hasSmartStreams: Boolean,
    ): PinnedFirstStreamGroups {
        if (hasSmartStreams) {
            previous = emptyMap()
            sourceGroups = null
            cached = empty
            return empty
        }
        val samePins = pins == pinnedSourceIds
        if (samePins && sourceGroups === groups) return cached

        if (!samePins) {
            ranks = buildMap {
                pinnedSourceIds.forEachIndexed { index, key ->
                    if (key !in this) put(key, index)
                }
            }
        }
        val next = HashMap<String, Provider>(groups.size)
        val pinned = ArrayList<StreamListSection>()
        val remaining = ArrayList<StreamListSection>()
        for (group in groups) {
            val old = previous[group.addonId]
            val provider = if (samePins && old != null && old.group === group) old else {
                Provider(group, sectionsFor(group, ranks))
            }
            next[group.addonId] = provider
            for (section in provider.sections) {
                if (section.pinRank == null) remaining.add(section) else pinned.add(section)
            }
        }
        pinned.sortBy { it.pinRank }
        previous = next
        sourceGroups = groups
        if (!samePins) pins = pinnedSourceIds.toList()
        cached = PinnedFirstStreamGroups(pinned, remaining)
        return cached
    }
}

private fun sectionsFor(group: AddonStreamGroup, ranks: Map<String, Int>): List<StreamListSection> {
    if (group.isLocalDownload) return listOf(StreamListSection(group, pinRank = -1))
    if (ranks.isEmpty() || group.addonId.startsWith("debrid:")) return listOf(StreamListSection(group))

    // Classify once. Building a set of whole StreamItems also hashes nested metadata.
    val pinned = mutableMapOf<Int, MutableList<StreamItem>>()
    val remaining = mutableListOf<StreamItem>()
    for (stream in group.streams) {
        val rank = if (stream.isDirectDebridStream && stream.isInstalledAddonStream) null else {
            ranks[PinnedStreamSourcesRepository.sourceKeyFor(group.addonId, stream.sourceName)]
        }
        if (rank == null) remaining.add(stream) else pinned.getOrPut(rank) { mutableListOf() }.add(stream)
    }
    if (pinned.isEmpty()) return listOf(StreamListSection(group))
    return buildList {
        for ((rank, streams) in pinned) {
            val lifted = group.copy(
                addonName = streams.first().sourceName?.takeIf { it.isNotBlank() } ?: group.addonName,
                streams = streams,
                isLoading = false,
                error = null,
            )
            add(StreamListSection(lifted, rank))
        }
        if (remaining.isNotEmpty() || group.isLoading) add(StreamListSection(group.copy(streams = remaining)))
    }
}

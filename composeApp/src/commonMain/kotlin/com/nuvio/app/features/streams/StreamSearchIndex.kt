package com.nuvio.app.features.streams

/**
 * Prepares immutable searchable text once per stream-list snapshot.
 *
 * A new provider completion replaces the outer group list, but most provider groups
 * remain unchanged. Indexed stream text is therefore retained per group and reconciled
 * by its add-on identity plus occurrence ordinal.
 */
internal data class StreamSearchGroupKey(
    val addonId: String,
    val occurrence: Int,
)

internal data class IndexedStream(
    val stream: StreamItem,
    val searchableText: String,
)

internal data class IndexedStreamGroup(
    val key: StreamSearchGroupKey,
    val source: AddonStreamGroup,
    val indexedStreams: List<IndexedStream>,
)

/**
 * Reuses normalized text when a provider's immutable stream-list instance is unchanged.
 *
 * Add-on IDs are normally unique. The occurrence ordinal also makes the reconciliation
 * safe for malformed/legacy snapshots containing duplicate IDs. If duplicate ordering
 * changes, the source-list identity check prevents a different group's index being reused.
 */
internal fun reconcileIndexedStreamGroups(
    groups: List<AddonStreamGroup>,
    previous: List<IndexedStreamGroup>,
): List<IndexedStreamGroup> {
    val previousByKey = previous.associateBy(IndexedStreamGroup::key)
    val occurrences = HashMap<String, Int>(groups.size)

    return groups.map { group ->
        val occurrence = occurrences[group.addonId] ?: 0
        occurrences[group.addonId] = occurrence + 1
        val key = StreamSearchGroupKey(group.addonId, occurrence)
        val cached = previousByKey[key]

        if (cached != null && cached.source.streams === group.streams) {
            cached.copy(source = group)
        } else {
            IndexedStreamGroup(
                key = key,
                source = group,
                indexedStreams = group.streams.map { stream ->
                    IndexedStream(stream = stream, searchableText = streamSearchableText(stream))
                },
            )
        }
    }
}

internal class StreamSearchIndex(groups: List<AddonStreamGroup>) {
    internal val indexedGroups: List<IndexedStreamGroup> =
        reconcileIndexedStreamGroups(groups, emptyList())

    fun filter(terms: List<String>): List<AddonStreamGroup> =
        indexedGroups.map { group -> filterIndexedStreamGroup(group, terms) }
}

private data class CachedFilteredGroup(
    val indexedStreams: List<IndexedStream>,
    val filteredGroup: AddonStreamGroup,
)

private fun filterIndexedStreamGroup(
    group: IndexedStreamGroup,
    terms: List<String>,
): AddonStreamGroup = group.source.copy(
    streams = group.indexedStreams
        .filter { indexed -> terms.all { term -> indexed.searchableText.contains(term) } }
        .map(IndexedStream::stream),
)

internal class StreamSearchIndexCache {
    private var sourceGroups: List<AddonStreamGroup>? = null
    private var indexedGroups: List<IndexedStreamGroup>? = null
    private var cachedTerms: List<String>? = null
    private var cachedFilteredGroups: List<AddonStreamGroup>? = null
    private var cachedFilteredGroupsByKey: Map<StreamSearchGroupKey, CachedFilteredGroup> = emptyMap()

    /**
     * Avoid building or retaining a search index while the search field is blank or disabled.
     * For progressive provider snapshots, only new/replaced groups are reindexed and refiltered.
     */
    fun filter(groups: List<AddonStreamGroup>, terms: List<String>): List<AddonStreamGroup> {
        if (terms.isEmpty()) {
            sourceGroups = null
            indexedGroups = null
            cachedTerms = null
            cachedFilteredGroups = null
            cachedFilteredGroupsByKey = emptyMap()
            return groups
        }

        if (sourceGroups !== groups) {
            val canReuseFilteredGroups = cachedTerms == terms && cachedFilteredGroups != null
            val previousFilteredGroups = cachedFilteredGroupsByKey
            val nextIndexedGroups = reconcileIndexedStreamGroups(
                groups = groups,
                previous = indexedGroups.orEmpty(),
            )

            sourceGroups = groups
            indexedGroups = nextIndexedGroups

            if (canReuseFilteredGroups) {
                val nextFilteredByKey = LinkedHashMap<StreamSearchGroupKey, CachedFilteredGroup>(
                    nextIndexedGroups.size,
                )
                val updatedFilteredGroups = nextIndexedGroups.map { indexedGroup ->
                    val previous = previousFilteredGroups[indexedGroup.key]
                    val filteredGroup = if (
                        previous != null &&
                        previous.indexedStreams === indexedGroup.indexedStreams
                    ) {
                        // The searchable streams are identical; update loading/error metadata
                        // from the latest provider group while retaining the filtered list.
                        indexedGroup.source.copy(streams = previous.filteredGroup.streams)
                    } else {
                        filterIndexedStreamGroup(indexedGroup, terms)
                    }
                    nextFilteredByKey[indexedGroup.key] = CachedFilteredGroup(
                        indexedStreams = indexedGroup.indexedStreams,
                        filteredGroup = filteredGroup,
                    )
                    filteredGroup
                }
                cachedFilteredGroupsByKey = nextFilteredByKey
                cachedFilteredGroups = updatedFilteredGroups
            } else {
                cachedTerms = null
                cachedFilteredGroups = null
                cachedFilteredGroupsByKey = emptyMap()
            }
        }

        if (cachedTerms == terms) return checkNotNull(cachedFilteredGroups)

        val currentIndexedGroups = checkNotNull(indexedGroups)
        val filteredGroups = currentIndexedGroups.map { indexedGroup ->
            filterIndexedStreamGroup(indexedGroup, terms)
        }
        val filteredByKey = LinkedHashMap<StreamSearchGroupKey, CachedFilteredGroup>(
            currentIndexedGroups.size,
        )
        currentIndexedGroups.forEachIndexed { index, indexedGroup ->
            filteredByKey[indexedGroup.key] = CachedFilteredGroup(
                indexedStreams = indexedGroup.indexedStreams,
                filteredGroup = filteredGroups[index],
            )
        }

        cachedTerms = terms.toList()
        cachedFilteredGroups = filteredGroups
        cachedFilteredGroupsByKey = filteredByKey
        return filteredGroups
    }
}

private fun streamSearchableText(stream: StreamItem): String = buildString {
    stream.name?.let { append(it).append(' ') }
    stream.title?.let { append(it).append(' ') }
    stream.description?.let { append(it).append(' ') }
    stream.sourceName?.let { append(it).append(' ') }
    append(stream.addonName).append(' ')
    stream.behaviorHints.filename?.let { append(it).append(' ') }
    stream.badges.forEach { badge -> append(badge.name).append(' ') }
}.lowercase()

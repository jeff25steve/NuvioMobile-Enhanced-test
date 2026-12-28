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
): List<IndexedStreamGroup> = reconcileIndexedStreamGroups(groups, previous, streamGroupPositions(previous))

private fun streamGroupPositions(groups: List<IndexedStreamGroup>): Map<StreamSearchGroupKey, Int> =
    groups.indices.associateBy { groups[it].key }

private fun reconcileIndexedStreamGroups(
    groups: List<AddonStreamGroup>,
    previous: List<IndexedStreamGroup>,
    previousPositions: Map<StreamSearchGroupKey, Int>,
): List<IndexedStreamGroup> {
    val occurrences = HashMap<String, Int>(groups.size)

    return groups.map { group ->
        val occurrence = occurrences[group.addonId] ?: 0
        occurrences[group.addonId] = occurrence + 1
        val key = StreamSearchGroupKey(group.addonId, occurrence)
        val cached = previousPositions[key]?.let { previous[it] }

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

private fun filterIndexedStreamGroup(
    group: IndexedStreamGroup,
    terms: List<String>,
    previousMatches: List<StreamItem>? = null,
): AddonStreamGroup = group.source.copy(
    streams = filterIndexedStreamItems(group.indexedStreams, previousMatches) { indexed ->
        terms.all { term -> indexed.searchableText.contains(term) }
    },
)

internal inline fun filterIndexedStreamItems(
    indexedStreams: List<IndexedStream>,
    previousMatches: List<StreamItem>?,
    matches: (IndexedStream) -> Boolean,
): List<StreamItem> {
    if (previousMatches == null) {
        return indexedStreams.mapNotNull { indexed -> indexed.stream.takeIf { matches(indexed) } }
    }
    if (previousMatches.isEmpty()) return emptyList()

    // Prior results are an ordered subsequence of this exact indexed snapshot.
    // Walk the references once, avoiding text matching on already excluded streams.
    return buildList {
        var previousIndex = 0
        for (indexed in indexedStreams) {
            if (indexed.stream !== previousMatches[previousIndex]) continue
            if (matches(indexed)) add(indexed.stream)
            previousIndex++
            if (previousIndex == previousMatches.size) break
        }
    }
}

/**
 * A row containing a longer substring also contains each of its shorter parts.
 * Return null if a previously excluded row could now match, an empty list for
 * equivalent predicates, or just the terms that previous matches still need.
 */
internal fun additionalStreamSearchTerms(previous: List<String>?, terms: List<String>): List<String>? {
    if (previous == null) return null
    if (!previous.all { old -> terms.any { it.contains(old) } }) return null
    return terms.filterNot { term -> previous.any { it.contains(term) } }
}

internal class StreamSearchIndexCache {
    private var sourceGroups: List<AddonStreamGroup>? = null
    private var indexedGroups: List<IndexedStreamGroup> = emptyList()
    private var cachedTerms: List<String>? = null
    private var cachedFilteredGroups: List<AddonStreamGroup> = emptyList()

    fun filter(groups: List<AddonStreamGroup>, terms: List<String>): List<AddonStreamGroup> {
        if (terms.isEmpty()) {
            sourceGroups = null
            indexedGroups = emptyList()
            cachedTerms = null
            cachedFilteredGroups = emptyList()
            return groups
        }

        val providersChanged = sourceGroups !== groups
        val additional = if (cachedTerms == terms) {
            if (!providersChanged) return cachedFilteredGroups
            emptyList()
        } else {
            additionalStreamSearchTerms(cachedTerms, terms)
        }
        if (!providersChanged && additional?.isEmpty() == true) return cachedFilteredGroups

        // Index and results have the same provider order. On a provider change,
        // use one lookup table for both the search index and the earlier matches.
        val oldPositions = if (!providersChanged) emptyMap() else streamGroupPositions(indexedGroups)
        val current = if (!providersChanged) indexedGroups else {
            reconcileIndexedStreamGroups(groups, indexedGroups, oldPositions)
        }
        val filtered = current.mapIndexed { index, group ->
            val oldIndex = if (!providersChanged) index else oldPositions[group.key]
            val previousMatches = if (
                additional != null && oldIndex != null &&
                indexedGroups[oldIndex].indexedStreams === group.indexedStreams
            ) {
                cachedFilteredGroups[oldIndex].streams
            } else null

            when {
                previousMatches == null || additional == null -> filterIndexedStreamGroup(group, terms)
                additional.isEmpty() -> group.source.copy(streams = previousMatches)
                // Keep the full-index path for broad results to avoid an extra reference scan.
                previousMatches.size > group.indexedStreams.size / 2 -> filterIndexedStreamGroup(group, terms)
                else -> filterIndexedStreamGroup(group, additional, previousMatches)
            }
        }
        sourceGroups = groups
        indexedGroups = current
        cachedTerms = terms.toList()
        cachedFilteredGroups = filtered
        return filtered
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

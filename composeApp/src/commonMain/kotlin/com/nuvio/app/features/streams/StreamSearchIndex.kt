package com.nuvio.app.features.streams

/**
 * Prepares immutable searchable text once per stream-list snapshot.
 *
 * Stream selection search runs on every query edit. Keeping the normalized text alongside the
 * source stream avoids rebuilding and lowercasing the same multi-field string for each keystroke.
 */
internal class StreamSearchIndex(groups: List<AddonStreamGroup>) {
    private val sourceGroups = groups
    private val indexedGroups = groups.map { group ->
        IndexedStreamGroup(
            source = group,
            streams = group.streams.map { stream ->
                IndexedStream(stream = stream, searchableText = streamSearchableText(stream))
            },
        )
    }

    fun filter(terms: List<String>): List<AddonStreamGroup> {
        if (terms.isEmpty()) return sourceGroups

        return indexedGroups.map { group ->
            group.source.copy(
                streams = group.streams
                    .filter { indexed -> terms.all { term -> indexed.searchableText.contains(term) } }
                    .map(IndexedStream::stream),
            )
        }
    }
}

private data class IndexedStreamGroup(
    val source: AddonStreamGroup,
    val streams: List<IndexedStream>,
)

private data class IndexedStream(
    val stream: StreamItem,
    val searchableText: String,
)

internal class StreamSearchIndexCache {
    private var sourceGroups: List<AddonStreamGroup>? = null
    private var index: StreamSearchIndex? = null
    private var cachedTerms: List<String>? = null
    private var cachedFilteredGroups: List<AddonStreamGroup>? = null

    /**
     * Avoid building or retaining a search index while the search field is blank or disabled.
     * Results are reused for the same query and group-list instance across unrelated recompositions.
     */
    fun filter(groups: List<AddonStreamGroup>, terms: List<String>): List<AddonStreamGroup> {
        if (terms.isEmpty()) {
            sourceGroups = null
            index = null
            cachedTerms = null
            cachedFilteredGroups = null
            return groups
        }

        if (sourceGroups !== groups) {
            sourceGroups = groups
            index = StreamSearchIndex(groups)
            cachedTerms = null
            cachedFilteredGroups = null
        }

        if (cachedTerms == terms) return checkNotNull(cachedFilteredGroups)

        return checkNotNull(index).filter(terms).also { filtered ->
            cachedTerms = terms.toList()
            cachedFilteredGroups = filtered
        }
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

package com.nuvio.app.features.streams

internal data class StreamSourceGroups(
    val streamsBySource: Map<String, List<StreamItem>>,
    val sortedSourceNames: List<String>,
)

internal data class GroupedStreamSections(
    val pinnedGroups: List<StreamSourceGroups>,
    val remainingGroups: List<StreamSourceGroups>,
)

internal fun groupStreamItemsBySource(streams: List<StreamItem>): StreamSourceGroups {
    val streamsBySource = streams.groupBy { stream ->
        stream.sourceName?.takeIf { it.isNotBlank() } ?: stream.addonName
    }
    return StreamSourceGroups(
        streamsBySource = streamsBySource,
        sortedSourceNames = streamsBySource.keys.sortedBy { it.lowercase() },
    )
}

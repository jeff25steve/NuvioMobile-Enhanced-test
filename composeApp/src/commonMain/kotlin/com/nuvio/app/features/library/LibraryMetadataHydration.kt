package com.nuvio.app.features.library

/** Selects only posters represented by currently visible lazy-layout keys. */
internal fun libraryVisibleMetadataItems(
    layoutMode: LibraryLayoutMode,
    visibleItemKeys: Set<String>,
    columns: Int,
    sections: List<LibrarySection>,
    projection: LibraryVerticalProjection,
    projectionEntryIndexes: Map<String, Int> = emptyMap(),
    horizontalVisibleItemKeys: Map<String, Set<String>> = emptyMap(),
    previewLimit: Int = 18,
): List<LibraryItem> {
    val visible = linkedMapOf<String, LibraryItem>()
    fun add(item: LibraryItem) {
        val key = item.libraryReleaseInfoKey()
        if (key !in visible) visible[key] = item
    }
    val entryIndexes = projectionEntryIndexes.ifEmpty {
        libraryProjectionEntryIndexByLazyKey(projection)
    }
    when (layoutMode) {
        LibraryLayoutMode.HORIZONTAL -> sections.forEach { section ->
            if ("library-horizontal:${section.type}" in visibleItemKeys) {
                val visiblePosterKeys = horizontalVisibleItemKeys[section.type].orEmpty()
                section.items.take(previewLimit.coerceAtLeast(0)).forEach { item ->
                    if (librarySectionItemKey(section.type, item) in visiblePosterKeys) add(item)
                }
            }
        }
        LibraryLayoutMode.VERTICAL -> if (columns > 0) visibleItemKeys.forEach { key ->
            val firstIndex = entryIndexes[key] ?: -1
            if (firstIndex >= 0) projection.rowAt(firstIndex / columns, columns).forEach { add(it.item) }
        }
        LibraryLayoutMode.LIST -> visibleItemKeys.forEach { key ->
            val index = entryIndexes[key] ?: -1
            projection.entries.getOrNull(index)?.item?.let(::add)
        }
    }
    return visible.values.toList()
}

/** Pre-indexes list and grid lazy keys once per projection rather than scanning on each scroll. */
internal fun libraryProjectionEntryIndexByLazyKey(
    projection: LibraryVerticalProjection,
): Map<String, Int> = buildMap(projection.entries.size * 2) {
    projection.entries.forEachIndexed { index, entry ->
        put("library-vertical:${entry.item.type}:${entry.item.id}", index)
        put("library-list:${libraryDisplayItemKey(entry.item)}", index)
    }
}


/** Forget unsuccessful lookups once their items leave the viewport so they can be retried on re-entry. */
internal fun retainVisibleMetadataRequestKeys(
    requestedKeys: MutableSet<String>,
    visibleItems: List<LibraryItem>,
) {
    val visibleKeys = visibleItems.mapTo(mutableSetOf(), LibraryItem::libraryReleaseInfoKey)
    requestedKeys.retainAll(visibleKeys)
}

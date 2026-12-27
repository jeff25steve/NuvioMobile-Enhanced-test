package com.nuvio.app.features.library

import com.nuvio.app.features.tracking.TrackingLibrarySorter
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.tracking.providerId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

internal data class LibraryProviderOrders(
    val ranks: Map<String, Map<String, Int>> = emptyMap(),
    val failed: Boolean = false,
)

internal fun LibrarySourceMode.librarySorter(): TrackingLibrarySorter? =
    providerId?.let(TrackingProviderRegistry::libraryProvider)?.listSorter

/**
 * Derive the provider-list identities used by Library sorting.
 *
 * The horizontal layout observes every section; the vertical/list layouts observe only
 * the selected section (falling back to the first section). Cloud and Servers do not
 * consume saved-library provider ordering.
 */
internal fun libraryProviderOrderListKeys(
    sections: List<LibrarySection>,
    sourceMode: LibraryViewMode,
    layoutMode: LibraryLayoutMode,
    selectedSectionKey: String?,
): List<String> {
    if (!sourceMode.showsLibrarySections) return emptyList()
    return if (layoutMode == LibraryLayoutMode.HORIZONTAL) {
        sections.map(LibrarySection::type)
    } else {
        listOfNotNull(
            sections.firstOrNull { it.type == selectedSectionKey }?.type
                ?: sections.firstOrNull()?.type,
        )
    }
}

internal fun observeLibraryProviderOrders(
    sorter: TrackingLibrarySorter?,
    listKeys: List<String>,
    sortOption: LibrarySortOption,
): Flow<LibraryProviderOrders> {
    if (sorter == null || listKeys.isEmpty()) return flowOf(LibraryProviderOrders())
    val observe: (String) -> Flow<List<String>?> = when (sortOption) {
        LibrarySortOption.ADDED_DESC, LibrarySortOption.ADDED_ASC ->
            { key -> sorter.observeAddedOrder(key, sortOption == LibrarySortOption.ADDED_DESC) }
        LibrarySortOption.RELEASED_DESC, LibrarySortOption.RELEASED_ASC ->
            { key -> sorter.observeReleaseOrder(key, sortOption == LibrarySortOption.RELEASED_DESC) }
        else -> return flowOf(LibraryProviderOrders())
    }
    return combine(listKeys.distinct().map { key ->
        observe(key).map { keys ->
            key to keys?.let { orderedKeys ->
                buildMap {
                    orderedKeys.forEachIndexed { index, item ->
                        // Provider aliases can resolve to the same visible title.
                        // Preserve the first occurrence in the requested direction.
                        if (item !in this) put(item, index)
                    }
                }
            }
        }.onStart { emit(key to null) }
    }) { orders ->
        LibraryProviderOrders(
            ranks = buildMap {
                for ((key, ranks) in orders) {
                    if (ranks != null) put(key, ranks)
                }
            },
        )
    }.catch { emit(LibraryProviderOrders(failed = true)) }.distinctUntilChanged()
}

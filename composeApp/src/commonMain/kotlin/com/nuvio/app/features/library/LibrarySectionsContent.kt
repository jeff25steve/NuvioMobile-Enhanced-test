package com.nuvio.app.features.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DisintegratingContainer
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.NuvioViewAllPillSize
import com.nuvio.app.core.ui.ScopedDisintegrationTracker
import com.nuvio.app.features.home.components.HomePosterCard
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.librarySections(
    displaySections: List<LibraryDisplaySection>,
    releaseInfoFor: (LibraryItem) -> String,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    sortOption: LibrarySortOption,
    posterPattern: String,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onSectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)?,
    onPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)?,
    onDisintegrated: (String) -> Unit,
    activeDownloadItemFor: ((LibraryItem) -> ActiveDownloadCard?)? = null,
    onActiveDownloadTogglePause: ((ActiveDownloadCard) -> Unit)? = null,
    onActiveDownloadRetry: ((ActiveDownloadCard) -> Unit)? = null,
    onShelfStateChanged: (String, LazyListState?) -> Unit,
) {
    items(
        items = displaySections,
        key = { section -> "library-horizontal:${section.type}" },
        contentType = { "library_horizontal_section" },
    ) { section ->
        val shelfState = rememberLazyListState()
        DisposableEffect(section.type, shelfState) {
            onShelfStateChanged(section.type, shelfState)
            onDispose { onShelfStateChanged(section.type, null) }
        }
        val itemCount = section.source?.items?.size ?: section.previewEntries.size
        val itemCountLabel = stringResource(
            if (itemCount == 1) Res.string.library_item_count_singular
            else Res.string.library_item_count_plural,
            itemCount,
        )
        NuvioShelfSection(
            title = localizedLibrarySectionTitle(section.type, section.displayTitle),
            entries = section.previewEntries,
            modifier = libraryContentTransitionModifier(),
            headerHorizontalPadding = 16.dp,
            rowContentPadding = PaddingValues(horizontal = 12.dp),
            itemSpacing = 8.dp,
            contentSpacing = 8.dp,
            showAccent = false,
            onViewAllClick = section.source
                ?.takeIf { it.items.size > LIBRARY_SECTION_PREVIEW_LIMIT }
                ?.let { source -> onSectionViewAllClick?.let { { it(source, sortOption) } } },
            viewAllPillSize = NuvioViewAllPillSize.Compact,
            itemCountLabel = itemCountLabel,
            viewAllTextLabel = stringResource(Res.string.library_view_all),
            key = { entry -> entry.globalKey },
            animatePlacement = true,
            state = shelfState,
        ) { entry ->
            val item = entry.item
            val activeDownload = activeDownloadItemFor?.invoke(item)
            val entrySource = entry.section
            DisintegratingContainer(
                disintegrating = entry.exiting,
                onDisintegrated = { onDisintegrated(entry.globalKey) },
            ) {
                if (activeDownload != null) {
                    ActiveDownloadPosterCard(
                        item = activeDownload,
                        posterPattern = posterPattern,
                        onClick = { if (!entry.exiting) onPosterClick?.invoke(item) },
                        onTogglePause = onActiveDownloadTogglePause?.let { callback -> { callback(activeDownload) } },
                        onRetry = onActiveDownloadRetry?.let { callback -> { callback(activeDownload) } },
                    )
                } else {
                    val posterItem = remember(item, posterPattern, releaseInfoFor) {
                        item.toPosterPreview(releaseInfoFor, posterPattern)
                    }
                    val posterKeys = remember(posterItem.type, posterItem.id) {
                        watchedItemKeys(type = posterItem.type, id = posterItem.id)
                    }
                    HomePosterCard(
                        item = posterItem,
                        isWatched = WatchingState.isPosterWatchedByKeys(
                            watchedKeys = watchedKeys,
                            posterKeys = posterKeys,
                            itemType = posterItem.type,
                            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        ),
                        onClick = if (entry.exiting) null else onPosterClick?.let { { it(item) } },
                        onLongClick = if (entry.exiting || entrySource == null) {
                            null
                        } else {
                            onPosterLongClick?.let { { it(item, entrySource) } }
                        },
                    )
                }
            }
        }
    }
}

/**
 * Visits only the visible preview prefix without materializing the temporary list returned by take().
 * The callback receives the original index so exiting items retain their shelf position.
 */
internal inline fun forEachLibraryPreviewItem(
    items: List<LibraryItem>,
    previewLimit: Int,
    action: (index: Int, item: LibraryItem) -> Unit,
) {
    require(previewLimit >= 0) { "previewLimit must be non-negative" }
    val endExclusive = minOf(items.size, previewLimit)
    for (index in 0 until endExclusive) {
        action(index, items[index])
    }
}

internal const val LIBRARY_SECTION_PREVIEW_LIMIT = 18

internal data class LibraryDisplayEntry(
    val globalKey: String,
    val item: LibraryItem,
    val section: LibrarySection?,
    val exiting: Boolean,
)

internal data class LibraryDisplaySection(
    val source: LibrarySection?,
    val type: String,
    val displayTitle: String,
    val previewEntries: List<LibraryDisplayEntry>,
)

private class LibraryExitingEntry(
    val item: LibraryItem,
    val sectionType: String,
    val sectionTitle: String,
    val index: Int,
)

internal class LibraryDisintegrationHolder {
    private val tracker = ScopedDisintegrationTracker<LibrarySourceMode, String, LibraryExitingEntry> { entry ->
        librarySectionItemKey(entry.sectionType, entry.item)
    }

    fun onExited(globalKey: String) {
        tracker.onDisintegrated(globalKey)
    }

    fun reset() {
        tracker.reset()
    }

    fun sync(
        sourceMode: LibrarySourceMode,
        sections: List<LibrarySection>,
        previewLimit: Int,
        request: DisintegrationRequest<String>?,
    ): List<LibraryDisplaySection> {
        require(previewLimit >= 0) { "previewLimit must be non-negative" }
        val previewCapacity = sections.sumOf { section -> minOf(section.items.size, previewLimit) }
        val current = ArrayList<LibraryExitingEntry>(previewCapacity)
        sections.forEach { section ->
            forEachLibraryPreviewItem(section.items, previewLimit) { index, item ->
                current += LibraryExitingEntry(item, section.type, section.displayTitle, index)
            }
        }
        val exitingBySection = tracker.sync(sourceMode, current, request)
            .asSequence()
            .filter { entry -> entry.exiting }
            .map { entry -> entry.item }
            .groupBy { entry -> entry.sectionType }
        val seenTypes = HashSet<String>(sections.size)
        val result = ArrayList<LibraryDisplaySection>(sections.size + 1)

        for (section in sections) {
            seenTypes += section.type
            val entries = ArrayList<LibraryDisplayEntry>(minOf(section.items.size, previewLimit) + 1)
            val entryKeys = HashSet<String>(minOf(section.items.size, previewLimit) + 1)
            forEachLibraryPreviewItem(section.items, previewLimit) { _, item ->
                val key = librarySectionItemKey(section.type, item)
                entries += LibraryDisplayEntry(
                    globalKey = key,
                    item = item,
                    section = section,
                    exiting = false,
                )
                entryKeys += key
            }
            exitingBySection[section.type]?.sortedBy { it.index }?.forEach { ex ->
                val key = librarySectionItemKey(section.type, ex.item)
                if (entryKeys.add(key)) {
                    entries.add(
                        ex.index.coerceIn(0, entries.size),
                        LibraryDisplayEntry(key, ex.item, section, exiting = true),
                    )
                }
            }
            result += LibraryDisplaySection(section, section.type, section.displayTitle, entries)
        }

        for ((type, list) in exitingBySection) {
            if (type in seenTypes) continue
            val sorted = list.sortedBy { it.index }
            val entries = sorted.map { ex ->
                LibraryDisplayEntry(librarySectionItemKey(type, ex.item), ex.item, section = null, exiting = true)
            }
            result += LibraryDisplaySection(null, type, sorted.first().sectionTitle, entries)
        }

        return result
    }
}

@Composable
internal fun libraryEmptyTitle(sourceMode: LibrarySourceMode): String = when (sourceMode) {
    LibrarySourceMode.LOCAL -> stringResource(Res.string.library_empty_title)
    LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_empty_title)
    LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_empty_title)
    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_empty_title)
    LibrarySourceMode.ANILIST -> stringResource(Res.string.library_anilist_empty_title)
    LibrarySourceMode.WETRAKR -> stringResource(Res.string.library_wetrakr_empty_title)
    LibrarySourceMode.PUBLICMETADB -> stringResource(Res.string.library_publicmetadb_empty_title)
}

@Composable
internal fun libraryEmptyMessage(sourceMode: LibrarySourceMode): String = when (sourceMode) {
    LibrarySourceMode.LOCAL -> stringResource(Res.string.library_empty_message)
    LibrarySourceMode.TRAKT -> stringResource(Res.string.library_trakt_empty_message)
    LibrarySourceMode.SIMKL -> stringResource(Res.string.library_simkl_empty_message)
    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_empty_message)
    LibrarySourceMode.ANILIST -> stringResource(Res.string.library_anilist_empty_message)
    LibrarySourceMode.WETRAKR -> stringResource(Res.string.library_wetrakr_empty_message)
    LibrarySourceMode.PUBLICMETADB -> stringResource(Res.string.library_publicmetadb_empty_message)
}

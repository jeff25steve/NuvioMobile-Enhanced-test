package com.nuvio.app.features.library

import androidx.compose.runtime.remember

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.poster.withCustomPosterUrl
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioPosterFallbackArtwork
import com.nuvio.app.core.ui.NuvioPosterShape
import com.nuvio.app.core.ui.ResolvedPosterImageUrls
import com.nuvio.app.core.ui.resolvePosterImageUrls
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.aspectRatio
import com.nuvio.app.core.ui.cardWidth
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadProgressBar
import com.nuvio.app.features.downloads.DownloadProgressSpinner
import com.nuvio.app.features.downloads.DownloadRevealImage
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.StoredOfflineMeta
import com.nuvio.app.features.downloads.sizeOnDiskBytes
import com.nuvio.app.features.downloads.animatedDownloadProgress
import com.nuvio.app.features.downloads.formatDownloadBadgeProgress
import com.nuvio.app.features.downloads.formatDownloadPercent
import com.nuvio.app.features.downloads.sortedForSeriesDownloads
import com.nuvio.app.features.downloads.statusCounts
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Compact, content-layer overview of the offline library. Counts are titles, not individual
 * episode files; unfinished includes queued, downloading, paused and failed title work.
 */
@Composable
internal fun LibraryDownloadedSummary(
    completedTitleCount: Int,
    unfinishedTitleCount: Int,
    modifier: Modifier = Modifier,
    customLocationSelected: Boolean = false,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.library_downloaded_summary_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(
                            if (customLocationSelected) {
                                Res.string.library_downloaded_summary_custom_location
                            } else {
                                Res.string.library_downloaded_summary_location
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DownloadedSummaryMetric(
                    count = completedTitleCount,
                    label = stringResource(Res.string.library_downloaded_summary_ready_label),
                    modifier = Modifier.weight(1f),
                )
                DownloadedSummaryMetric(
                    count = unfinishedTitleCount,
                    label = stringResource(Res.string.library_downloaded_summary_unfinished_label),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DownloadedSummaryMetric(
    count: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.heightIn(min = 72.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Clip,
            )
        }
    }
}


/** Actual bytes occupied by offline downloads, using the existing on-disk size rule. */
internal fun downloadedLibraryStorageBytes(downloads: List<DownloadItem>): Long =
    downloads.sumOf { it.sizeOnDiskBytes }

/** A library title with downloads still in progress, shown as a filling poster. */
internal data class ActiveDownloadCard(
    val title: String,
    val poster: String?,
    val isShow: Boolean,
    /** The movie's id, or the show's id for a show. */
    val contentId: String,
    /** Canonical media type, separate from content ID to prevent cross-type collisions. */
    val contentType: String = if (isShow) "series" else "movie",
    /** The show's priority is downloading, queued, failed, then paused. */
    val status: DownloadStatus,
    /** Overall progress, counting finished episodes as complete. */
    val progressFraction: Float,
    /** One entry per episode (a single entry for a movie). */
    val segmentProgresses: List<Float>,
    /** The movie's download; null for a show. */
    val movieDownload: DownloadItem? = null,
    val completedEpisodeCount: Int = 0,
    val totalEpisodeCount: Int = 0,
    val failedEpisodeCount: Int = 0,
)

/**
 * Resolve the active-download artwork through the same custom-poster overlay and original-art
 * fallback contract used by the standard poster cards.
 */
internal fun activeDownloadPosterImageUrls(
    item: ActiveDownloadCard,
    pattern: String,
): ResolvedPosterImageUrls {
    val preview = MetaPreview(
        id = item.contentId,
        type = if (item.isShow) "series" else "movie",
        name = item.title,
        poster = item.poster,
    ).withCustomPosterUrl(pattern)
    return resolvePosterImageUrls(preview.poster, preview.rawPosterUrl)
}

internal val LibraryItem.isSeries: Boolean
    get() = type.trim().lowercase() in setOf("series", "tv", "show", "tvshow", "tv show")

/** Stable Downloaded-tab identity; common TV aliases represent the same series entity. */
internal fun downloadedLibraryContentKey(id: String, type: String): String =
    "${normalizedDownloadedMediaType(type)}:${id.trim()}"

internal fun downloadedLibraryContentKey(item: LibraryItem): String =
    downloadedLibraryContentKey(item.id, item.type)

internal fun downloadedLibraryContentKey(download: DownloadItem): String =
    downloadedLibraryContentKey(
        download.contentId,
        download.parentMetaType.ifBlank { if (download.isEpisode) "series" else "movie" },
    )

private fun normalizedDownloadedMediaType(type: String): String =
    when (val normalized = type.trim().lowercase()) {
        "tv", "show", "tvshow", "tv show" -> "series"
        "film" -> "movie"
        else -> normalized
    }

private fun LibraryItem.matchesDownloadedRecord(download: DownloadItem): Boolean =
    downloadedLibraryContentKey(this) == downloadedLibraryContentKey(download)

/**
 * The Downloaded tab's sections: downloaded titles keep the sections they have in the Saved
 * tab, and titles that aren't saved go into one section per type.
 */
internal fun buildDownloadedSections(
    savedSections: List<LibrarySection>,
    savedItems: List<LibraryItem>,
    downloadItems: List<DownloadItem>,
    offlineMetadataFor: (showId: String) -> StoredOfflineMeta?,
): List<LibrarySection> = buildDownloadedSectionsFromGroups(
    savedSections = savedSections,
    savedItems = savedItems,
    downloadsByContentKey = downloadItems.groupBy(::downloadedLibraryContentKey),
    offlineMetadataFor = offlineMetadataFor,
)

private fun buildDownloadedSectionsFromGroups(
    savedSections: List<LibrarySection>,
    savedItems: List<LibraryItem>,
    downloadsByContentKey: Map<String, List<DownloadItem>>,
    offlineMetadataFor: (showId: String) -> StoredOfflineMeta?,
): List<LibrarySection> {
    if (downloadsByContentKey.isEmpty()) return emptyList()
    val savedItemsByKey = savedItems.associateBy(::downloadedLibraryContentKey)
    val downloadedTitles = downloadsByContentKey.map { (contentKey, downloads) ->
        val first = downloads.maxWith(
            compareBy<DownloadItem> { it.createdAtEpochMs }.thenBy { it.id },
        )
        val contentId = first.contentId
        val contentType = first.parentMetaType.ifBlank { if (first.isEpisode) "series" else "movie" }
        val offlineMeta = offlineMetadataFor(contentId)?.takeIf { metadata ->
            normalizedDownloadedMediaType(metadata.type) == normalizedDownloadedMediaType(contentType)
        }
        savedItemsByKey[contentKey]?.withReleaseInfoFallback(offlineMeta)
            ?: downloads.toLibraryItem(contentId, contentType, offlineMeta)
    }.distinctBy(::downloadedLibraryContentKey)
        // Progress changes must not reorder a title. Download creation time is stable.
        .sortedWith(
            compareByDescending<LibraryItem> { it.savedAtEpochMs }
                .thenBy { it.type }
                .thenBy { it.id },
        )
    val downloadedByKey = downloadedTitles.associateBy(::downloadedLibraryContentKey)
    val placedKeys = mutableSetOf<String>()
    val sections = savedSections.mapNotNull { section ->
        val matching = section.items.mapNotNull { downloadedByKey[downloadedLibraryContentKey(it)] }
        placedKeys += matching.map(::downloadedLibraryContentKey)
        matching.takeIf { it.isNotEmpty() }?.let { section.copy(items = it) }
    }.toMutableList()
    downloadedTitles
        .filter { downloadedLibraryContentKey(it) !in placedKeys }
        .groupBy { it.type }
        .forEach { (type, items) ->
            val index = sections.indexOfFirst { it.type == type }
            if (index >= 0) {
                sections[index] = sections[index].copy(items = sections[index].items + items)
            } else {
                sections += LibrarySection(type, type.toLibraryDisplayTitle(), items)
            }
        }
    return sections
}
private fun LibraryItem.withReleaseInfoFallback(offlineMeta: StoredOfflineMeta?): LibraryItem {
    val fallback = offlineMeta?.releaseInfo?.takeIf { it.isNotBlank() }
    return if (releaseInfo.isNullOrBlank() && fallback != null) copy(releaseInfo = fallback) else this
}

/** A library entry for a downloaded title that isn't saved, built from what the downloads know. */
private fun List<DownloadItem>.toLibraryItem(
    contentId: String,
    contentType: String,
    offlineMeta: StoredOfflineMeta?,
): LibraryItem {
    val first = maxWith(compareBy<DownloadItem> { it.createdAtEpochMs }.thenBy { it.id })
    val defaultType = if (first.isEpisode) "series" else "movie"
    return LibraryItem(
        id = contentId,
        type = normalizedDownloadedMediaType(contentType.ifBlank { defaultType }),
        name = offlineMeta?.title?.ifBlank { null } ?: first.title,
        poster = offlineMeta?.poster ?: first.poster,
        banner = offlineMeta?.background ?: first.background,
        logo = offlineMeta?.logo ?: first.logo,
        description = offlineMeta?.description,
        releaseInfo = offlineMeta?.releaseInfo?.takeIf { it.isNotBlank() },
        imdbRating = offlineMeta?.imdbRating,
        genres = offlineMeta?.genres.orEmpty(),
        posterShape = PosterShape.Poster,
        imdbId = contentId.takeIf { it.startsWith("tt") },
        savedAtEpochMs = maxOf { it.createdAtEpochMs },
    )
}

internal data class DownloadedLibraryEntry(
    val libraryItem: LibraryItem,
    val activeCard: ActiveDownloadCard,
)

internal data class DownloadedLibraryProjection(
    val activeEntries: List<DownloadedLibraryEntry>,
    val completedSections: List<LibrarySection>,
)

/**
 * Incremental download index and Downloaded-tab projection cache.
 *
 * Byte-count, status and updatedAt changes refresh active cards, but do not invalidate the
 * downloaded title sections. Group membership is updated by download ID so a progress tick
 * replaces one record instead of regrouping every download.
 */
internal class DownloadedLibraryProjectionCache(
    private val maxMemoTitles: Int = 20_000,
) {
    private val downloadsById = linkedMapOf<String, DownloadItem>()
    private val contentKeyById = linkedMapOf<String, String>()
    private val idsByContentKey = linkedMapOf<String, LinkedHashSet<String>>()
    private val groupedDownloads = linkedMapOf<String, List<DownloadItem>>()
    private val sectionInputsById = linkedMapOf<String, DownloadedLibrarySectionInput>()
    private var previousItems: List<DownloadItem> = emptyList()
    private var sectionRevision = 0L

    private var cachedSavedSections: List<LibrarySection>? = null
    private var cachedSavedItems: List<LibraryItem>? = null
    private var cachedSectionsRevision = Long.MIN_VALUE
    private var cachedSections: List<LibrarySection> = emptyList()

    private var cachedProjectionSections: List<LibrarySection>? = null
    private var cachedItems: List<LibraryItem> = emptyList()
    // The existing unique title list remains the oversized fallback. Additional
    // memo state never exceeds maxMemoTitles and holds only current active cards.
    private val indexedProjectionItems = linkedMapOf<String, IndexedValue<LibraryItem>>()
    private val dirtyProjectionKeys = linkedSetOf<String>()
    private val activeEntriesByKey = mutableMapOf<String, DownloadedLibraryEntry>()
    private var activeEntriesSnapshot: List<DownloadedLibraryEntry>? = null
    private var memoEnabled = false
    private var cachedCompletedSourceSections: List<LibrarySection>? = null
    private var cachedActiveKeys: Set<String>? = null
    private var cachedCompletedSections: List<LibrarySection> = emptyList()

    /** Returns a revision that changes only when title-section inputs change. */
    fun updateDownloads(items: List<DownloadItem>): Long {
        updateDownloadIndex(items)
        return sectionRevision
    }

    fun downloadsForContentKey(contentKey: String): List<DownloadItem> =
        groupedDownloads[contentKey].orEmpty()

    fun sectionsFor(
        savedSections: List<LibrarySection>,
        savedItems: List<LibraryItem>,
        revision: Long,
        offlineMetadataFor: (showId: String) -> StoredOfflineMeta?,
    ): List<LibrarySection> {
        if (
            cachedSavedSections !== savedSections ||
            cachedSavedItems !== savedItems ||
            cachedSectionsRevision != revision
        ) {
            cachedSections = buildDownloadedSectionsFromGroups(
                savedSections = savedSections,
                savedItems = savedItems,
                downloadsByContentKey = groupedDownloads,
                offlineMetadataFor = offlineMetadataFor,
            )
            cachedSavedSections = savedSections
            cachedSavedItems = savedItems
            cachedSectionsRevision = revision
            cachedProjectionSections = null
            cachedItems = emptyList()
            resetActiveProjection()
            cachedCompletedSourceSections = null
            cachedActiveKeys = null
            cachedCompletedSections = emptyList()
        }
        return cachedSections
    }

    /** Rebuilds only live progress cards; completed sections are reused until membership changes. */
    fun project(sections: List<LibrarySection>): DownloadedLibraryProjection {
        if (cachedProjectionSections !== sections) {
            cachedProjectionSections = sections
            resetActiveProjection()
            // Bound input rows (including duplicates) before retaining a keyed
            // corpus. Prepare first-winner order once, without an extra title list.
            memoEnabled = sections.sumOf { it.items.size.toLong() } <= maxMemoTitles
            cachedItems = if (memoEnabled) {
                for (section in sections) {
                    for (item in section.items) {
                        val key = downloadedLibraryContentKey(item)
                        if (key !in indexedProjectionItems) {
                            indexedProjectionItems[key] = IndexedValue(indexedProjectionItems.size, item)
                            dirtyProjectionKeys += key
                        }
                    }
                }
                emptyList()
            } else {
                sections.asSequence()
                    .flatMap { it.items.asSequence() }
                    .distinctBy(::downloadedLibraryContentKey)
                    .toList()
            }
            cachedCompletedSourceSections = null
            cachedActiveKeys = null
        }
        val activeEntries = if (memoEnabled) {
            for (key in dirtyProjectionKeys) {
                val item = indexedProjectionItems[key]?.value ?: continue
                activeEntryFor(item, key)?.let { entry ->
                    activeEntriesByKey[key] = entry
                    activeEntriesSnapshot = null
                }
            }
            dirtyProjectionKeys.clear()
            activeEntriesSnapshot ?: activeEntriesByKey.entries
                .sortedBy { indexedProjectionItems.getValue(it.key).index }
                .map { it.value }
                .also { activeEntriesSnapshot = it }
        } else {
            cachedItems.mapNotNull { item -> activeEntryFor(item, downloadedLibraryContentKey(item)) }
        }
        val activeKeys = activeEntries.mapTo(linkedSetOf()) { entry ->
            downloadedLibraryContentKey(entry.libraryItem)
        }
        if (cachedCompletedSourceSections !== sections || cachedActiveKeys != activeKeys) {
            cachedCompletedSections = sections.mapNotNull { section ->
                section.copy(
                    items = section.items.filterNot { item ->
                        downloadedLibraryContentKey(item) in activeKeys
                    },
                ).takeIf { it.items.isNotEmpty() }
            }
            cachedCompletedSourceSections = sections
            cachedActiveKeys = activeKeys
        }
        return DownloadedLibraryProjection(
            activeEntries = activeEntries,
            completedSections = cachedCompletedSections,
        )
    }

    private fun activeEntryFor(item: LibraryItem, key: String): DownloadedLibraryEntry? {
        val group = downloadsForContentKey(key)
        // A group with no unfinished row cannot produce an action card, regardless
        // of media type. Avoid sorting all completed episode files on cold rebuilds.
        if (group.none { it.status != DownloadStatus.Completed }) return null
        return activeDownloadShelfItem(
            item = item,
            allDownloads = group,
            downloadsAreForItem = true,
        )?.let { card -> DownloadedLibraryEntry(libraryItem = item, activeCard = card) }
    }

    private fun resetActiveProjection() {
        indexedProjectionItems.clear()
        dirtyProjectionKeys.clear()
        activeEntriesByKey.clear()
        activeEntriesSnapshot = null
        memoEnabled = false
    }

    private fun retireProjectionGroup(key: String) {
        if (key !in indexedProjectionItems) return
        dirtyProjectionKeys += key
        // Drop the exact old card immediately, even when the Downloaded tab
        // is not visible. The next projection reads only the current group.
        if (activeEntriesByKey.remove(key) != null) activeEntriesSnapshot = null
    }

    private fun updateDownloadIndex(items: List<DownloadItem>) {
        if (items === previousItems) return
        var sameOrder = previousItems.size == items.size
        if (sameOrder) {
            for (index in items.indices) {
                val previous = previousItems[index]
                val updated = items[index]
                if (previous.id != updated.id) {
                    sameOrder = false
                    break
                }
                if (previous !== updated) replaceIndexedDownload(previous, updated)
            }
        }
        if (!sameOrder) rebuildDownloadIndex(items)
        previousItems = items
    }

    private fun rebuildDownloadIndex(items: List<DownloadItem>) {
        // Removed or reordered groups can no longer certify an old active card.
        // This also retires a previous inventory before its replacement is read.
        dirtyProjectionKeys.addAll(indexedProjectionItems.keys)
        activeEntriesByKey.clear()
        activeEntriesSnapshot = null
        downloadsById.clear()
        contentKeyById.clear()
        idsByContentKey.clear()
        groupedDownloads.clear()
        val nextSectionInputs = linkedMapOf<String, DownloadedLibrarySectionInput>()
        items.forEach { item ->
            val contentKey = downloadedLibraryContentKey(item)
            downloadsById[item.id] = item
            contentKeyById[item.id] = contentKey
            idsByContentKey.getOrPut(contentKey) { linkedSetOf() }.add(item.id)
            nextSectionInputs[item.id] = item.toDownloadedLibrarySectionInput()
        }
        if (nextSectionInputs != sectionInputsById) {
            sectionInputsById.clear()
            sectionInputsById.putAll(nextSectionInputs)
            sectionRevision += 1L
        }
        idsByContentKey.keys.toList().forEach(::refreshGroup)
    }

    private fun replaceIndexedDownload(previous: DownloadItem, updated: DownloadItem) {
        val previousKey = contentKeyById[previous.id]
        val nextKey = downloadedLibraryContentKey(updated)
        val nextSectionInput = updated.toDownloadedLibrarySectionInput()
        if (sectionInputsById[updated.id] != nextSectionInput) {
            sectionInputsById[updated.id] = nextSectionInput
            sectionRevision += 1L
        }
        if (previousKey != null && previousKey != nextKey) {
            idsByContentKey[previousKey]?.remove(previous.id)
            refreshGroup(previousKey)
        }
        downloadsById[updated.id] = updated
        contentKeyById[updated.id] = nextKey
        idsByContentKey.getOrPut(nextKey) { linkedSetOf() }.add(updated.id)
        refreshGroup(nextKey)
    }

    private fun refreshGroup(contentKey: String) {
        retireProjectionGroup(contentKey)
        val ids = idsByContentKey[contentKey]
        if (ids.isNullOrEmpty()) {
            idsByContentKey.remove(contentKey)
            groupedDownloads.remove(contentKey)
            return
        }
        groupedDownloads[contentKey] = ids.mapNotNull(downloadsById::get)
    }
}

private data class DownloadedLibrarySectionInput(
    val downloadId: String,
    val contentKey: String,
    val isEpisode: Boolean,
    val title: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val createdAtEpochMs: Long,
)

private fun DownloadItem.toDownloadedLibrarySectionInput() = DownloadedLibrarySectionInput(
    downloadId = id,
    contentKey = downloadedLibraryContentKey(this),
    isEpisode = isEpisode,
    title = title,
    poster = poster,
    background = background,
    logo = logo,
    createdAtEpochMs = createdAtEpochMs,
)

internal fun libraryItemsForMetadataHydration(
    sourceMode: LibraryViewMode,
    allItems: List<LibraryItem>,
    sections: List<LibrarySection>,
): List<LibraryItem> = if (sourceMode == LibraryViewMode.Downloaded) {
    sections.flatMap { it.items }.distinctBy(LibraryItem::libraryReleaseInfoKey)
} else {
    allItems
}

/** Keep active/problem titles in a separate action shelf and leave only completed titles below. */
internal fun projectDownloadedLibrary(
    sections: List<LibrarySection>,
    downloads: List<DownloadItem>,
): DownloadedLibraryProjection {
    val items = sections.flatMap { it.items }.distinctBy(::downloadedLibraryContentKey)
    val downloadsByContentKey = downloads.groupBy(::downloadedLibraryContentKey)
    val activeEntries = items.mapNotNull { item ->
        activeDownloadShelfItem(item, downloadsByContentKey[downloadedLibraryContentKey(item)].orEmpty())
            ?.let { card -> DownloadedLibraryEntry(libraryItem = item, activeCard = card) }
    }
    val activeKeys = activeEntries.mapTo(mutableSetOf()) { downloadedLibraryContentKey(it.libraryItem) }
    val completedSections = sections.mapNotNull { section ->
        section.copy(items = section.items.filterNot { downloadedLibraryContentKey(it) in activeKeys })
            .takeIf { it.items.isNotEmpty() }
    }
    return DownloadedLibraryProjection(activeEntries, completedSections)
}

/** IDs of failed episode downloads for a series; paused work is deliberately excluded. */
internal fun failedSeriesDownloadIds(
    seriesId: String,
    downloads: List<DownloadItem>,
    seriesType: String = "series",
): List<String> = downloads
    .asSequence()
    .filter { download ->
        download.isEpisode &&
            downloadedLibraryContentKey(download) == downloadedLibraryContentKey(seriesId, seriesType) &&
            download.status == DownloadStatus.Failed
    }
    .map { it.id }
    .toList()

/** The in-progress state of [item]'s downloads, or null when nothing is left to download. */
internal fun activeDownloadShelfItem(
    item: LibraryItem,
    allDownloads: List<DownloadItem>,
    downloadsAreForItem: Boolean = false,
): ActiveDownloadCard? {
    // Anime add-ons can supply either episodic or standalone titles under the same ID.
    // Preserve the existing standalone controls while unfinished, then use episode controls.
    val isAnime = item.type.trim().equals("anime", ignoreCase = true)
    val unfinishedAnimeMovie = if (isAnime) {
        allDownloads.firstOrNull {
            !it.isEpisode && it.status != DownloadStatus.Completed &&
                (downloadsAreForItem || item.matchesDownloadedRecord(it))
        }
    } else {
        null
    }
    val isEpisodicAnime = isAnime && unfinishedAnimeMovie == null &&
        allDownloads.any { it.isEpisode && (downloadsAreForItem || item.matchesDownloadedRecord(it)) }
    if (!item.isSeries && !isEpisodicAnime) {
        val movie = unfinishedAnimeMovie ?: allDownloads.firstOrNull { !it.isEpisode && (downloadsAreForItem || item.matchesDownloadedRecord(it)) }
        if (movie == null || movie.status == DownloadStatus.Completed) return null
        return ActiveDownloadCard(
            title = item.name.ifBlank { movie.title },
            poster = item.poster ?: movie.poster,
            isShow = false,
            contentId = item.id,
            contentType = normalizedDownloadedMediaType(item.type),
            status = movie.status,
            progressFraction = movie.progressFraction,
            segmentProgresses = listOf(movie.progressFraction),
            movieDownload = movie,
            totalEpisodeCount = 1,
        )
    }

    // The Library screen and projection pass the pre-indexed group for this content key.
    // Keep the defensive filter so other direct callers may still pass a wider collection safely.
    val episodes = allDownloads
        .filter { it.isEpisode && (downloadsAreForItem || item.matchesDownloadedRecord(it)) }
        .sortedForSeriesDownloads()
    val counts = episodes.statusCounts()
    if (!counts.hasActive && counts.paused == 0 && counts.failed == 0) return null

    val segmentProgresses = episodes.map { episode ->
        when (episode.status) {
            DownloadStatus.Completed -> 1f
            DownloadStatus.Downloading, DownloadStatus.Paused -> episode.progressFraction
            else -> 0f
        }
    }
    return ActiveDownloadCard(
        title = item.name,
        poster = item.poster,
        isShow = true,
        contentId = item.id,
        contentType = normalizedDownloadedMediaType(item.type),
        status = when {
            counts.downloading > 0 -> DownloadStatus.Downloading
            counts.queued > 0 -> DownloadStatus.Queued
            counts.failed > 0 -> DownloadStatus.Failed
            else -> DownloadStatus.Paused
        },
        progressFraction = segmentProgresses.average().toFloat(),
        segmentProgresses = segmentProgresses,
        completedEpisodeCount = episodes.count { it.status == DownloadStatus.Completed },
        totalEpisodeCount = episodes.size,
        failedEpisodeCount = counts.failed,
    )
}

@Composable
internal fun ActiveDownloadPosterCard(
    item: ActiveDownloadCard,
    posterPattern: String,
    onClick: () -> Unit,
    onTogglePause: (() -> Unit)?,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fillMaxWidth: Boolean = false,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val cardShape = RoundedCornerShape(posterCardStyle.cornerRadiusDp.dp)
    val cardWidth = NuvioPosterShape.Poster.cardWidth(basePosterWidthDp = posterCardStyle.widthDp)
    val posterImages = remember(item.contentId, item.poster, item.isShow, item.title, posterPattern) {
        activeDownloadPosterImageUrls(item, posterPattern)
    }
    val progress = animatedDownloadProgress(item.progressFraction)
    val isPaused = item.status == DownloadStatus.Paused

    Column(
        modifier = if (fillMaxWidth) modifier.fillMaxWidth() else modifier.width(cardWidth),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(NuvioPosterShape.Poster.aspectRatio)
                .clip(cardShape)
                .background(MaterialTheme.nuvio.colors.surface)
                .nuvioCardDepth(shape = cardShape, surface = NuvioCardDepthSurface.Posters)
                .clickable(onClick = onClick),
        ) {
            DownloadRevealImage(
                imageUrl = posterImages.primaryUrl,
                fallbackImageUrl = posterImages.fallbackUrl,
                contentDescription = item.title,
                segmentProgresses = item.segmentProgresses,
                dimAlpha = if (isPaused) 0.5f else 0.35f,
                edgeColor = if (isPaused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxSize(),
                placeholder = { PosterPlaceholder(isQueued = item.status == DownloadStatus.Queued, title = item.title) },
            )
            Box(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                StatusBadge(item = item, progress = progress, modifier = Modifier.align(Alignment.TopStart))
                if (item.status == DownloadStatus.Failed && onRetry != null) {
                    RetryButton(
                        onClick = onRetry,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                } else if (item.isShow && item.failedEpisodeCount > 0 && onRetry != null) {
                    RetryButton(
                        onClick = onRetry,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
                if (onTogglePause != null && item.status != DownloadStatus.Failed) {
                    PauseResumeButton(
                        showsPause = item.status != DownloadStatus.Paused,
                        onClick = onTogglePause,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }
            if (item.status == DownloadStatus.Downloading && !item.isShow) {
                MovieProgressOverlay(progress = progress.takeIf { item.progressFraction > 0f })
            }
        }
        PosterCaption(item = item, progress = progress)
    }
}

@Composable
private fun BoxScope.PosterPlaceholder(isQueued: Boolean, title: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        NuvioPosterFallbackArtwork(title = title, modifier = Modifier.fillMaxSize())
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)),
                    ),
                ),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(8.dp),
        ) {
            Icon(
                imageVector = if (isQueued) Icons.Rounded.Schedule else Icons.Rounded.ArrowDownward,
                contentDescription = null,
                modifier = Modifier.size(30.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatusBadge(
    item: ActiveDownloadCard,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (containerColor, contentColor) = when (item.status) {
        DownloadStatus.Downloading -> colors.primary to colors.onPrimary
        DownloadStatus.Queued -> colors.surfaceContainerHigh.copy(alpha = 0.92f) to colors.primary
        DownloadStatus.Paused -> colors.errorContainer.copy(alpha = 0.92f) to colors.onErrorContainer
        else -> colors.surfaceContainer.copy(alpha = 0.92f) to colors.onSurface
    }
    val percentText = formatDownloadPercent(progress)
    val episodesText = "${item.completedEpisodeCount}/${item.totalEpisodeCount}"
    val text = when (item.status) {
        DownloadStatus.Downloading -> when {
            item.isShow -> stringResource(Res.string.downloads_progress_episodes, item.completedEpisodeCount, item.totalEpisodeCount)
            item.progressFraction <= 0f -> stringResource(Res.string.downloads_connecting)
            else -> percentText
        }
        DownloadStatus.Queued -> {
            val queued = stringResource(Res.string.downloads_status_queued)
            if (item.isShow) stringResource(Res.string.downloads_episodes_queued, episodesText, queued) else queued
        }
        DownloadStatus.Paused -> {
            val paused = stringResource(Res.string.downloads_badge_paused)
            when {
                item.isShow -> "$episodesText $paused"
                item.progressFraction > 0f -> percentText
                else -> paused
            }
        }
        DownloadStatus.Failed -> stringResource(Res.string.downloads_status_failed)
        DownloadStatus.Completed -> ""
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        border = if (item.status == DownloadStatus.Queued) BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)) else null,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (item.status) {
                DownloadStatus.Downloading -> DownloadProgressSpinner(
                    progress = progress.takeIf { it > 0f },
                    color = contentColor,
                    strokeWidth = 1.75.dp,
                )
                DownloadStatus.Queued -> BadgeIcon(Icons.Rounded.Schedule, contentColor)
                DownloadStatus.Paused -> BadgeIcon(Icons.Rounded.Pause, contentColor)
                else -> Unit
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = contentColor,
            )
        }
    }
}

@Composable
private fun BadgeIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(10.dp), tint = tint)
}

@Composable
private fun RetryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(48.dp),
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.72f),
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.fillMaxSize(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(Res.string.action_retry),
                modifier = Modifier.size(18.dp),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun PauseResumeButton(
    showsPause: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(48.dp),
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.65f),
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.fillMaxSize(),
        ) {
            Icon(
                imageVector = if (showsPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (showsPause) Res.string.downloads_action_pause else Res.string.action_resume),
                modifier = Modifier.size(18.dp),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun BoxScope.MovieProgressOverlay(progress: Float?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .padding(6.dp),
    ) {
        DownloadProgressBar(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
        )
    }
}

@Composable
private fun PosterCaption(item: ActiveDownloadCard, progress: Float) {
    val captionColor = if (item.status == DownloadStatus.Queued) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (item.isShow) {
                DownloadProgressSpinner(
                    progress = progress,
                    color = MaterialTheme.colorScheme.primary,
                    size = 11.dp,
                    strokeWidth = 1.8.dp,
                )
            }
            Text(
                text = item.captionText(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = captionColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActiveDownloadCard.captionText(): String {
    if (isShow) {
        return stringResource(Res.string.downloads_episodes_out_of_downloaded, completedEpisodeCount, totalEpisodeCount)
    }
    val movie = movieDownload ?: return ""
    return when (status) {
        DownloadStatus.Downloading -> formatDownloadBadgeProgress(movie.downloadedBytes, movie.totalBytes)
        DownloadStatus.Queued -> stringResource(Res.string.downloads_status_queued)
        DownloadStatus.Paused -> stringResource(Res.string.downloads_badge_paused)
        DownloadStatus.Failed -> stringResource(Res.string.downloads_status_failed)
        DownloadStatus.Completed -> ""
    }
}


package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

internal sealed interface DownloadsRootEntry {
    val key: String
    val addedAtEpochMs: Long

    data class Movie(val item: DownloadItem) : DownloadsRootEntry {
        override val key: String get() = item.id
        override val addedAtEpochMs: Long get() = item.createdAtEpochMs
    }

    data class Show(
        val episodes: List<DownloadItem>,
        val downloadingCount: Int,
    ) : DownloadsRootEntry {
        override val key: String get() = "show:${episodes.first().parentMetaId}"
        override val addedAtEpochMs: Long get() = episodes.maxOf { it.createdAtEpochMs }
    }
}

/**
 * Complete rows and per-show unfinished counts are the only inputs to the
 * downloaded grouping. Active bytes, current speed and pause/retry status do not affect it.
 */
internal class RootCompletedDownloadInput(
    private val rows: List<DownloadItem>,
    private val unfinishedByShow: Map<String, Int>,
) {
    // Completed actions can depend on the exact current row, not just its values.
    override fun equals(other: Any?): Boolean =
        other is RootCompletedDownloadInput &&
            unfinishedByShow == other.unfinishedByShow &&
            rows.size == other.rows.size &&
            rows.indices.all { rows[it] === other.rows[it] }

    override fun hashCode(): Int = 31 * rows.size + unfinishedByShow.hashCode()

    fun entries(): List<DownloadsRootEntry> {
        val movies = rows
            .filterNot { it.isEpisode }
            .map { DownloadsRootEntry.Movie(it) }
        val shows = rows
            .filter { it.isEpisode }
            .groupBy { it.parentMetaId }
            .map { (showId, episodes) ->
                DownloadsRootEntry.Show(
                    episodes = episodes.sortedForSeriesDownloads(),
                    downloadingCount = unfinishedByShow[showId] ?: 0,
                )
            }
        return (movies + shows).sortedByDescending { it.addedAtEpochMs }
    }
}

internal data class RootDownloadInventory(
    val active: List<DownloadItem>,
    val completed: RootCompletedDownloadInput,
)

internal fun projectDownloadsRoot(items: List<DownloadItem>): RootDownloadInventory {
    val active = ArrayList<DownloadItem>()
    val completed = ArrayList<DownloadItem>()
    val unfinishedByShow = mutableMapOf<String, Int>()
    for (item in items) {
        if (item.status == DownloadStatus.Completed) {
            completed.add(item)
        } else {
            active.add(item)
            if (item.isEpisode) {
                val showId = item.parentMetaId
                unfinishedByShow[showId] = (unfinishedByShow[showId] ?: 0) + 1
            }
        }
    }
    return RootDownloadInventory(active, RootCompletedDownloadInput(completed, unfinishedByShow))
}

internal data class DownloadsRootPresentation(
    val active: List<DownloadItem>,
    val downloaded: List<DownloadsRootEntry>,
)

private class RootDownloadItemsIdentity(private val items: List<DownloadItem>) {
    override fun equals(other: Any?): Boolean = other is RootDownloadItemsIdentity && items === other.items
    override fun hashCode(): Int = items.size
}

/** An observed profile replacement retires the prior composition-local memo. */
internal data class DownloadsRootOwner(
    val profileIndex: Int?,
    val profileId: String?,
    val userId: String?,
    val ownerRevision: Long,
)

/** One composition-local grouping, replaced whenever a complete row or count actually changes. */
@Composable
internal fun rememberDownloadsRootPresentation(
    items: List<DownloadItem>,
    owner: DownloadsRootOwner,
): DownloadsRootPresentation {
    val inventory = remember(owner, RootDownloadItemsIdentity(items)) { projectDownloadsRoot(items) }
    val entries = remember(owner, inventory.completed) { inventory.completed.entries() }
    return DownloadsRootPresentation(inventory.active, entries)
}

package com.nuvio.app.features.downloads

internal enum class DownloadStorageOrder {
    Original,
    Largest,
    Smallest,
}

internal sealed interface DownloadedEntry {
    val key: String
    val addedAtEpochMs: Long

    data class Movie(val item: DownloadItem) : DownloadedEntry {
        override val key: String get() = item.id
        override val addedAtEpochMs: Long get() = item.createdAtEpochMs
    }

    data class Show(
        val episodes: List<DownloadItem>,
        val downloadingCount: Int,
    ) : DownloadedEntry {
        override val key: String get() = "show:${episodes.first().parentMetaId}"
        override val addedAtEpochMs: Long get() = episodes.maxOf { it.createdAtEpochMs }
    }
}

internal fun List<DownloadItem>.downloadedEntries(
    order: DownloadStorageOrder = DownloadStorageOrder.Original,
): List<DownloadedEntry> {
    val completed = filter { it.status == DownloadStatus.Completed }
    val downloadingByShow = filter { it.isEpisode && it.status != DownloadStatus.Completed }
        .groupingBy { it.parentMetaId }
        .eachCount()
    val movies = completed
        .filterNot { it.isEpisode }
        .map { DownloadedEntry.Movie(it) }
    val shows = completed
        .filter { it.isEpisode }
        .groupBy { it.parentMetaId }
        .map { (showId, episodes) ->
            DownloadedEntry.Show(
                episodes = episodes.sortedForSeriesDownloads(),
                downloadingCount = downloadingByShow[showId] ?: 0,
            )
        }
    val recent = (movies + shows).sortedByDescending { it.addedAtEpochMs }
    if (order == DownloadStorageOrder.Original) return recent

    // Compute group totals once, not on every comparator invocation. Stable
    // sorting retains original recent order for equal sizes and unknowns.
    val sized = recent.map { entry -> entry to entry.knownStorageBytes() }
    val knownFirst = compareBy<Pair<DownloadedEntry, Long?>> { it.second == null }
    val comparator = when (order) {
        DownloadStorageOrder.Largest -> knownFirst.thenByDescending { it.second ?: 0L }
        DownloadStorageOrder.Smallest -> knownFirst.thenBy { it.second ?: 0L }
        DownloadStorageOrder.Original -> error("Original order was handled above")
    }
    return sized.sortedWith(comparator).map { it.first }
}

// Completed transfers retain their recorded size. An explicit zero is a
// known size; absent/invalid total and no positive recorded bytes is unknown.
internal fun DownloadItem.knownStorageBytes(): Long? =
    if (status == DownloadStatus.Completed) {
        totalBytes?.takeIf { it >= 0L } ?: downloadedBytes.takeIf { it > 0L }
    } else null

internal fun DownloadedEntry.knownStorageBytes(): Long? {
    return when (this) {
        is DownloadedEntry.Movie -> item.knownStorageBytes()
        is DownloadedEntry.Show -> {
            var total = 0L
            // A partially known group cannot be compared as if complete. Keep
            // scanning after saturation so an unknown later episode stays unknown.
            for (episode in episodes) {
                val bytes = episode.knownStorageBytes() ?: return null
                total = if (bytes > Long.MAX_VALUE - total) Long.MAX_VALUE else total + bytes
            }
            total
        }
    }
}

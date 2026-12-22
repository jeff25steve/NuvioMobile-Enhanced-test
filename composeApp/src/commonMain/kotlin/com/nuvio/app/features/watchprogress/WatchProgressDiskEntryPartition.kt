package com.nuvio.app.features.watchprogress

internal data class WatchProgressDiskEntryPartition(
    val progressEntries: List<WatchProgressEntry>,
    val liveTvEntries: List<WatchProgressEntry>,
)

/** The decoder owns the list. Reuse it when no legacy Live TV rows need removal. */
internal fun partitionWatchProgressDiskEntries(
    entries: List<WatchProgressEntry>,
): WatchProgressDiskEntryPartition {
    val firstLive = entries.indexOfFirst { it.isLiveTvEntry() }
    if (firstLive < 0) return WatchProgressDiskEntryPartition(entries, emptyList())

    val progress = ArrayList<WatchProgressEntry>(firstLive)
    progress.addAll(entries.subList(0, firstLive))
    val live = arrayListOf(entries[firstLive])
    val remaining = entries.listIterator(firstLive + 1)
    while (remaining.hasNext()) {
        val entry = remaining.next()
        if (entry.isLiveTvEntry()) live.add(entry) else progress.add(entry)
    }
    return WatchProgressDiskEntryPartition(progress, live)
}

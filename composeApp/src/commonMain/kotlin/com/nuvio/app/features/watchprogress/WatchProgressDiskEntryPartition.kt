package com.nuvio.app.features.watchprogress

internal data class WatchProgressDiskEntryPartition(
    val progressEntries: List<WatchProgressEntry>,
    val liveTvEntries: List<WatchProgressEntry>,
)

/** Partitions a decoded disk snapshot in one pass, allocating only the categories present. */
internal fun partitionWatchProgressDiskEntries(
    entries: Collection<WatchProgressEntry>,
): WatchProgressDiskEntryPartition {
    var progressEntries: ArrayList<WatchProgressEntry>? = null
    var liveTvEntries: ArrayList<WatchProgressEntry>? = null

    for (entry in entries) {
        if (entry.isLiveTvEntry()) {
            val destination = liveTvEntries ?: ArrayList<WatchProgressEntry>().also { liveTvEntries = it }
            destination += entry
        } else {
            val destination = progressEntries ?: ArrayList<WatchProgressEntry>().also { progressEntries = it }
            destination += entry
        }
    }

    return WatchProgressDiskEntryPartition(
        progressEntries = progressEntries ?: emptyList(),
        liveTvEntries = liveTvEntries ?: emptyList(),
    )
}

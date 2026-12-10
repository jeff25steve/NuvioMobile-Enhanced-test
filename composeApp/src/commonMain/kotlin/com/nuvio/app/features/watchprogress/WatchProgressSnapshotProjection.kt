package com.nuvio.app.features.watchprogress

/**
 * Sorts a detached Watch Progress snapshot for UI publication without creating a second list.
 * The standard Kotlin list sort is stable, preserving source order for equal timestamps.
 */
internal fun sortWatchProgressSnapshot(
    entries: MutableList<WatchProgressEntry>,
): List<WatchProgressEntry> {
    entries.sortByDescending { it.lastUpdatedEpochMs }
    return entries
}

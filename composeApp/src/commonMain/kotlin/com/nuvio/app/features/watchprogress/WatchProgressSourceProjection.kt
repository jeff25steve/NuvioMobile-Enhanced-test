package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.WatchProgressSource

internal fun projectWatchProgressSourceEntries(
    source: WatchProgressSource,
    nuvioEntries: Collection<WatchProgressEntry>,
    providerEntries: Collection<WatchProgressEntry>,
): List<WatchProgressEntry> = if (source.providerId == null) {
    nuvioEntries.toList()
} else {
    providerEntries.toList()
}

/**
 * Selects only the active source snapshot.
 * The local snapshot is already detached from the repository map, so it can be reused;
 * provider snapshots are copied because they are provider-owned collections.
 */
internal fun selectWatchProgressSourceEntries(
    source: WatchProgressSource,
    nuvioEntries: () -> List<WatchProgressEntry>,
    providerEntries: () -> Collection<WatchProgressEntry>,
): List<WatchProgressEntry> = if (source.providerId == null) {
    nuvioEntries()
} else {
    providerEntries().toList()
}

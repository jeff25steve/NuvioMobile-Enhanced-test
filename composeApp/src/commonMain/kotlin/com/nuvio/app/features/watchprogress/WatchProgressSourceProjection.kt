package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.TrackingProgressSnapshot
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.tracking.providerId

internal class WatchProgressRead(
    val entries: MutableList<WatchProgressEntry>,
    val providerSnapshot: TrackingProgressSnapshot?,
)

/** Take one source snapshot. Only the detached rows may be filtered or sorted in place. */
internal inline fun readWatchProgress(
    source: WatchProgressSource,
    overlay: ProviderProgressMetadataOverlay,
    localSnapshot: () -> MutableList<WatchProgressEntry>,
    providerSnapshot: (TrackingProviderId) -> TrackingProgressSnapshot?,
): WatchProgressRead {
    val providerId = source.providerId
    if (providerId == null) {
        val entries = localSnapshot()
        entries.removeAll { it.isLiveTvEntry() }
        return WatchProgressRead(entries, null)
    }
    val snapshot = providerSnapshot(providerId)
    val entries = overlay.project(source, snapshot?.entries.orEmpty(), WatchProgressEntry::isLiveTvEntry)
    return WatchProgressRead(entries, snapshot)
}

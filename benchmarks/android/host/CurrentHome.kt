package com.nuvio.bench

import com.nuvio.app.features.watchprogress.*

internal fun HomeFixture.publish() = run {
    val read = readWatchProgress(source, overlay, ::local) { provider() }
    val missing = read.entries.filter(WatchProgressEntry::needsRemoteMetadataEnrichment)
    Triple(sortWatchProgressSnapshot(read.entries), missing, read.providerSnapshot)
}

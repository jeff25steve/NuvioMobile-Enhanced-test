package com.nuvio.bench

import com.nuvio.app.features.home.HomeNextUpHistory
import com.nuvio.app.features.watchprogress.*

internal fun HomeFixture.publish() = run {
    val read = readWatchProgress(source, overlay, ::local) { provider() }
    val missing = read.entries.filter(WatchProgressEntry::needsRemoteMetadataEnrichment)
    Triple(sortWatchProgressSnapshot(read.entries), missing, read.providerSnapshot)
}

@Suppress("UNUSED_PARAMETER")
internal fun HomeFixture.mappingInput(
    history: HomeNextUpHistory, entries: List<WatchProgressEntry>, id: String,
) = history.forEpisodeMapping(id, providerOwnsCompletedHistory = remote)

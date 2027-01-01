package com.nuvio.bench

import com.nuvio.app.features.home.HomeNextUpHistory
import com.nuvio.app.features.watchprogress.*

// Mirror the old provider-change path through currentEntries, publish and
// resolveRemoteMetadata. Provider snapshots themselves cost only a field read.
internal fun HomeFixture.publish() = run {
    fun current(): MutableList<WatchProgressEntry> {
        val incoming = provider()?.entries.orEmpty()
        val rows = projectWatchProgressSourceEntries(source, local(), incoming)
        return if (remote) overlay.project(source, rows, WatchProgressEntry::isLiveTvEntry)
        else rows.filterNotTo(ArrayList(rows.size)) { it.isLiveTvEntry() }
    }
    val entries = sortWatchProgressSnapshot(current())
    val snapshot = provider()
    val missing = current().filter(WatchProgressEntry::needsRemoteMetadataEnrichment)
    Triple(entries, missing, snapshot)
}

@Suppress("UNUSED_PARAMETER")
internal fun HomeFixture.mappingInput(
    history: HomeNextUpHistory, entries: List<WatchProgressEntry>, id: String,
) = entries

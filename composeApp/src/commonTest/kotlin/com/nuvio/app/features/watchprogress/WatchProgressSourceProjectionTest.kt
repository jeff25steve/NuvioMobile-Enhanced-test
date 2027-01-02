package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.TrackingProgressSnapshot
import com.nuvio.app.features.tracking.WatchProgressSource
import kotlin.test.Test
import kotlin.test.assertEquals

class WatchProgressSourceProjectionTest {
    @Test
    fun `remote source excludes every Nuvio progress entry`() {
        val nuvioEntries = listOf(
            entry(parentMetaId = "shared", updatedAt = 200L),
            entry(parentMetaId = "nuvio-only", updatedAt = 300L),
        )
        val providerEntries = listOf(
            entry(parentMetaId = "shared", updatedAt = 100L),
        )

        listOf(WatchProgressSource.TRAKT, WatchProgressSource.SIMKL).forEach { source ->
            val projected = readWatchProgress(
                source = source,
                overlay = ProviderProgressMetadataOverlay(),
                localSnapshot = { nuvioEntries.toMutableList() },
                providerSnapshot = { TrackingProgressSnapshot(entries = providerEntries) },
            )

            assertEquals(providerEntries, projected.entries)
        }
    }

    @Test
    fun `Nuvio source excludes every provider progress entry`() {
        val nuvioEntries = listOf(entry(parentMetaId = "nuvio"))
        val providerEntries = listOf(entry(parentMetaId = "provider"))

        val projected = readWatchProgress(
            source = WatchProgressSource.NUVIO_SYNC,
            overlay = ProviderProgressMetadataOverlay(),
            localSnapshot = { nuvioEntries.toMutableList() },
            providerSnapshot = { TrackingProgressSnapshot(entries = providerEntries) },
        )

        assertEquals(nuvioEntries, projected.entries)
    }

    @Test
    fun publicationTakesOnlyOneSnapshotAndNeverTouchesTheInactiveHistory() {
        val older = entry("older", 1L)
        val newer = entry("newer", 2L)
        val incoming = listOf(older, newer, entry("tv").copy(providerAddonId = "live-tv"))
        var reads = 0
        val remote = readWatchProgress(
            WatchProgressSource.TRAKT, ProviderProgressMetadataOverlay(),
            localSnapshot = { error("copied inactive local history") },
            providerSnapshot = {
                reads++
                TrackingProgressSnapshot(incoming, setOf("hidden$reads"), hasLoadedRemoteProgress = true)
            },
        )
        assertEquals(listOf(older, newer), remote.entries)
        assertEquals(setOf("hidden1"), remote.providerSnapshot?.hiddenContentIds)
        assertEquals(listOf(newer, older), sortWatchProgressSnapshot(remote.entries))
        assertEquals(older, incoming.first())
        assertEquals(1, reads)
        val local = readWatchProgress(
            WatchProgressSource.NUVIO_SYNC, ProviderProgressMetadataOverlay(),
            localSnapshot = { incoming.toMutableList() },
            providerSnapshot = { error("read inactive provider") },
        )
        assertEquals(listOf(older, newer), local.entries)
        assertEquals(null, local.providerSnapshot)
    }

    private fun entry(
        parentMetaId: String,
        updatedAt: Long = 1L,
    ): WatchProgressEntry = WatchProgressEntry(
        contentType = "series",
        parentMetaId = parentMetaId,
        parentMetaType = "series",
        videoId = "$parentMetaId:1:1",
        title = parentMetaId,
        seasonNumber = 1,
        episodeNumber = 1,
        lastPositionMs = 10L,
        durationMs = 100L,
        lastUpdatedEpochMs = updatedAt,
    )
}

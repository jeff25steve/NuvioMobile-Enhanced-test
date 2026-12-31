package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DownloadStructuralProjectionHostTest {
    private fun item(index: Int, status: DownloadStatus = if (index < 5) DownloadStatus.Downloading else DownloadStatus.Completed) =
        DownloadItem(
            id = "download-$index", contentType = "series", parentMetaId = "show", parentMetaType = "series",
            videoId = "show:1:${index+1}", title = "Show", streamTitle = "stream", providerName = "demo",
            seasonNumber = 1, episodeNumber = index+1, fileName = "$index.mkv",
            localFileUri = if (status == DownloadStatus.Completed) "file:/$index.mkv" else null,
            status = status, createdAtEpochMs = index.toLong(), updatedAtEpochMs = index.toLong(),
        )

    private class CountingItems(private val delegate: List<DownloadItem>) : AbstractList<DownloadItem>() {
        var reads = 0
            private set
        override val size: Int get() = delegate.size
        override fun get(index: Int): DownloadItem {
            reads++
            return delegate[index]
        }
    }

    @Test
    fun threeHundredProgressUpdatesDoNotReadInventoryOrChangeStructuralSnapshot() {
        val projection = DownloadStructuralProjection()
        var items: List<DownloadItem> = List(600, ::item)
        val initial = projection.update(items, forceOwnerReset = true)
        assertTrue(initial.hasActiveDownloads)
        repeat(300) { event ->
            val index = event % 5
            val previous = items[index]
            val next = previous.copy(downloadedBytes = event + 100L, totalBytes = 10_000, updatedAtEpochMs = event + 1000L)
            items = items.toMutableList().also { it[index] = next }
            val counted = CountingItems(items)
            val snapshot = projection.update(
                counted,
                completedMayHaveChanged = couldChangeDownloadPlaybackAvailability(previous, next),
                activeMayHaveChanged = previous.isActive != next.isActive,
            )
            assertSame(initial, snapshot)
            assertEquals(0, counted.reads)
        }
    }

    @Test
    fun exactCompletedIdentityUriFilenameAndOrderingInvalidateButProgressDoesNot() {
        val projection = DownloadStructuralProjection()
        val a = item(5)
        val b = item(6)
        var rows = listOf(a,b)
        var snapshot = projection.update(rows, forceOwnerReset = true)
        fun assertChange(next: List<DownloadItem>) {
            val previous = snapshot
            snapshot = projection.update(next)
            assertTrue(snapshot.playbackAvailabilityRevision > previous.playbackAvailabilityRevision)
            rows = next
        }
        // Every actual field used by playable lookup, including local resolver fallback.
        assertChange(listOf(a.copy(localFileUri = "content://fixture/a"), b))
        assertChange(listOf(rows[0].copy(fileName = "renamed.mkv"),b))
        assertChange(listOf(rows[0].copy(videoId = "different-video"),b))
        assertChange(listOf(rows[0].copy(parentMetaId = "other-show"),b))
        assertChange(listOf(rows[0].copy(parentMetaType = "movie"),b))
        assertChange(listOf(rows[0].copy(contentType = "movie"),b))
        assertChange(listOf(rows[0].copy(seasonNumber = 2, episodeNumber = 10),b))
        assertChange(rows.reversed())
        val progress = rows.toMutableList().also { it[0] = it[0].copy(downloadedBytes = 123) }
        assertSame(snapshot, projection.update(progress))
        assertChange(listOf(rows[0]))
    }

    @Test
    fun exactActiveStatusAndMissingLocalFileTransitionsRemainVisible() {
        val projection = DownloadStructuralProjection()
        val pending = item(0, DownloadStatus.Queued)
        val complete = item(10, DownloadStatus.Completed)
        var snapshot = projection.update(listOf(pending,complete), forceOwnerReset = true)
        val firstRevision = snapshot.playbackAvailabilityRevision
        assertTrue(snapshot.hasActiveDownloads)
        val downloading = pending.copy(status=DownloadStatus.Downloading)
        assertSame(snapshot,projection.update(listOf(downloading,complete),
            completedMayHaveChanged=couldChangeDownloadPlaybackAvailability(pending,downloading),
            activeMayHaveChanged=pending.isActive!=downloading.isActive))
        val paused = downloading.copy(status=DownloadStatus.Paused)
        snapshot = projection.update(listOf(paused,complete),
            completedMayHaveChanged=couldChangeDownloadPlaybackAvailability(downloading,paused),
            activeMayHaveChanged=downloading.isActive!=paused.isActive)
        assertFalse(snapshot.hasActiveDownloads)
        assertEquals(firstRevision,snapshot.playbackAvailabilityRevision)
        val missing = complete.markLocalFileUnavailable(5L)
        val removed = projection.update(listOf(paused,missing),
            completedMayHaveChanged=couldChangeDownloadPlaybackAvailability(complete,missing),
            activeMayHaveChanged=complete.isActive!=missing.isActive)
        assertTrue(removed.playbackAvailabilityRevision > snapshot.playbackAvailabilityRevision)
        assertFalse(removed.hasActiveDownloads)
        assertEquals(DownloadStatus.Failed,missing.status)
    }

    @Test
    fun ownerReloadAndResetAlwaysRetirePreviousInventoryEvenIfKeysEqual() {
        val projection=DownloadStructuralProjection()
        val sameRows=listOf(item(5))
        val a=projection.update(sameRows,forceOwnerReset=true)
        val b=projection.update(sameRows,forceOwnerReset=true)
        val c=projection.update(emptyList(),forceOwnerReset=true)
        val d=projection.update(sameRows,forceOwnerReset=true)
        assertTrue(a.playbackAvailabilityRevision < b.playbackAvailabilityRevision)
        assertTrue(b.playbackAvailabilityRevision < c.playbackAvailabilityRevision)
        assertTrue(c.playbackAvailabilityRevision < d.playbackAvailabilityRevision)
        assertFalse(d.hasActiveDownloads)
    }

    @Test
    fun stalePreviousRevisionForcesExactReprojectionInsteadOfTrustingProgressFlags() {
        val projection = DownloadStructuralProjection()
        val oldOwnerRows = listOf(item(0), item(5))
        val old = projection.update(oldOwnerRows, forceOwnerReset = true)
        val newOwnerRows = listOf(item(9))
        val replacement = projection.update(newOwnerRows, forceOwnerReset = true)
        assertFalse(replacement.hasActiveDownloads)
        val counted = CountingItems(oldOwnerRows)
        val exact = projection.update(
            counted, completedMayHaveChanged = false, activeMayHaveChanged = false,
            expectedPlaybackRevision = old.playbackAvailabilityRevision,
            expectedHasActive = old.hasActiveDownloads,
        )
        assertTrue(counted.reads > 0)
        assertTrue(exact.playbackAvailabilityRevision > replacement.playbackAvailabilityRevision)
        assertTrue(exact.hasActiveDownloads)
    }
}

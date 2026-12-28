package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadNetworkPauseOwnershipTest {
    private val first = DownloadOperationKey(DownloadProfileOwner(1, "synthetic", "first"), "same-id")
    private val second = DownloadOperationKey(DownloadProfileOwner(2, "synthetic", "second"), "same-id")

    private fun item(key: DownloadOperationKey) = DownloadItem(
        id = key.downloadId,
        contentType = "movie",
        parentMetaId = "synthetic-title",
        parentMetaType = "movie",
        videoId = "synthetic-video",
        title = "Synthetic",
        streamTitle = "Synthetic",
        providerName = "Synthetic",
        fileName = "profile-${key.owner.profileIndex}.mp4",
        status = DownloadStatus.Downloading,
        downloadedBytes = 37,
        totalBytes = 100,
        createdAtEpochMs = 1,
        updatedAtEpochMs = 2,
    )

    private class Fixture {
        val activeOperations = mutableMapOf<DownloadOperationKey, Long>()
        val handles = mutableMapOf<DownloadOperationKey, DownloadsTaskHandle>()
        val items = mutableMapOf<DownloadOperationKey, DownloadItem>()
        val cancelled = mutableListOf<DownloadOperationKey>()
        val fallbackWrites = mutableListOf<DownloadOperationKey>()

        fun attach(key: DownloadOperationKey, generation: Long, onCancel: () -> Unit = {}) {
            activeOperations[key] = generation
            handles[key] = object : DownloadsTaskHandle {
                override fun cancel() {
                    cancelled += key
                    onCancel()
                }
            }
        }

        fun pause(key: DownloadOperationKey, generation: Long) {
            pauseOwnedDownloadOperation(key, generation, activeOperations, handles) { pausedKey ->
                fallbackWrites += pausedKey
                items[pausedKey] = checkNotNull(items[pausedKey]).markNetworkPaused(updatedAtEpochMs = 3)
            }
        }
    }

    @Test
    fun hiddenOwnerPausesWithoutTouchingAnIdenticalVisibleId() {
        val f = Fixture()
        f.items[first] = item(first)
        f.items[second] = item(second)
        f.attach(first, 1)
        f.attach(second, 2)
        f.pause(first, 1)
        assertEquals(listOf(first), f.cancelled)
        assertEquals(listOf(first), f.fallbackWrites)
        assertEquals(DownloadStatus.Paused, f.items[first]?.status)
        assertEquals(37L, f.items[first]?.downloadedBytes)
        assertEquals(100L, f.items[first]?.totalBytes)
        assertEquals(item(first).fileName, f.items[first]?.fileName)
        assertEquals(item(second), f.items[second])
        assertFalse(first in f.handles)
        assertEquals(2L, f.activeOperations[second])
        assertTrue(second in f.handles)
    }

    @Test
    fun hiddenOwnerPausesEvenWhenVisibleProfileHasNoMatchingItem() {
        val f = Fixture()
        f.items[first] = item(first)
        f.attach(first, 1)
        f.pause(first, 1)
        assertEquals(listOf(first), f.cancelled)
        assertEquals(DownloadStatus.Paused, f.items[first]?.status)
        assertFalse(first in f.activeOperations)
    }

    @Test
    fun staleGenerationCannotCancelReplacementAndEarlyProgressWaitsForHandle() {
        val f = Fixture()
        f.items[first] = item(first)
        f.attach(first, 2)
        f.pause(first, 1)
        assertTrue(f.cancelled.isEmpty())
        assertEquals(2L, f.activeOperations[first])

        f.handles.remove(first)
        f.pause(first, 2)
        assertTrue(f.fallbackWrites.isEmpty())
        assertEquals(DownloadStatus.Downloading, f.items[first]?.status)
        f.attach(first, 2)
        f.pause(first, 2)
        assertEquals(listOf(first), f.cancelled)
        assertEquals(DownloadStatus.Paused, f.items[first]?.status)
    }

    @Test
    fun synchronousNativeTerminalCallbackIsNotRewoundAndReplacementIsUntouched() {
        val f = Fixture()
        f.items[first] = item(first)
        f.attach(first, 1) {
            f.items[first] = item(first).copy(status = DownloadStatus.Completed, downloadedBytes = 100)
            f.activeOperations.remove(first)
            f.handles.remove(first)
        }
        f.pause(first, 1)
        assertTrue(f.fallbackWrites.isEmpty())
        assertEquals(DownloadStatus.Completed, f.items[first]?.status)
        assertEquals(100L, f.items[first]?.downloadedBytes)

        f.items[first] = item(first)
        f.attach(first, 2) { f.attach(first, 3) }
        f.pause(first, 2)
        assertEquals(3L, f.activeOperations[first])
        assertTrue(first in f.handles)
        assertTrue(f.fallbackWrites.isEmpty())
        assertEquals(DownloadStatus.Downloading, f.items[first]?.status)
    }

    @Test
    fun pausedFallbackNeverChangesCompletedOrFailedRows() {
        val completed = item(first).copy(status = DownloadStatus.Completed)
        val failed = item(first).copy(status = DownloadStatus.Failed, errorMessage = "synthetic")
        assertEquals(completed, completed.markNetworkPaused(3))
        assertEquals(failed, failed.markNetworkPaused(3))
    }
}

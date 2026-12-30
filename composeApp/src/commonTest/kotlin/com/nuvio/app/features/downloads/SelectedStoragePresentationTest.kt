package com.nuvio.app.features.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SelectedStoragePresentationTest {
    @Test
    fun fullSelectedVolumeDoesNotInventFreeSpaceOrSubtractAllLocations() {
        val shown = selectedStoragePresentation(500L, DeviceStorageStats(100L, 0L))
        assertEquals(500L, shown.recordedDownloadsBytes)
        assertEquals(100L, shown.volume?.usedBytes)
        assertEquals(0L, shown.volume?.freeBytes)
        assertEquals(1f, shown.volume?.usedFraction)
        assertEquals(0f, shown.volume?.freeFraction)
    }

    @Test
    fun entirelyFreeAndPartialVolumeUseTheObservedCapacityExactly() {
        val free = selectedStoragePresentation(0L, DeviceStorageStats(100L, 100L))
        assertEquals(0f, free.volume?.usedFraction)
        assertEquals(1f, free.volume?.freeFraction)
        val partial = selectedStoragePresentation(900L, DeviceStorageStats(100L, 25L))
        assertEquals(75L, partial.volume?.usedBytes)
        assertEquals(0.75f, partial.volume?.usedFraction)
        assertEquals(0.25f, partial.volume?.freeFraction)
        assertEquals(900L, partial.recordedDownloadsBytes)
    }

    @Test
    fun unknownOrInconsistentVolumeDoesNotAcquireAFalseBreakdown() {
        for (stats in listOf(null, DeviceStorageStats(0L, 0L), DeviceStorageStats(10L, 11L),
            DeviceStorageStats(10L, -1L), DeviceStorageStats(-1L, 0L))) {
            val shown = selectedStoragePresentation(42L, stats)
            assertNull(shown.volume)
            assertEquals(42L, shown.recordedDownloadsBytes)
        }
        assertNull(selectedStoragePresentation(-1L, null).recordedDownloadsBytes)
    }

    @Test
    fun lateVolumeSampleCannotCrossLocationGenerationEvenWithSameUriAgain() = runTest {
        val original = DownloadStorageLocationRequest("local-volume-a")
        var current = original
        val started = CompletableDeferred<String?>()
        val finished = CompletableDeferred<DeviceStorageStats>()
        val pending = async {
            readCurrentSelectedStorageStats(original, { current === it }) { uri ->
                started.complete(uri)
                finished.await()
            }
        }
        assertEquals("local-volume-a", started.await())
        current = DownloadStorageLocationRequest("local-volume-b")
        current = DownloadStorageLocationRequest("local-volume-a")
        finished.complete(DeviceStorageStats(100L, 25L))
        assertNull(pending.await())
        assertNull(readCurrentSelectedStorageStats(original, { current === it }) {
            error("A stale location must not be sampled")
        })
        assertEquals(DeviceStorageStats(80L, 20L),
            readCurrentSelectedStorageStats(current, { current === it }) { DeviceStorageStats(80L, 20L) })
    }
}

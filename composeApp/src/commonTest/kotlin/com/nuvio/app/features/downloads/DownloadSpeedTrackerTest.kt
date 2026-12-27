package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadSpeedTrackerTest {
    private fun item(bytes: Long, time: Long, status: DownloadStatus = DownloadStatus.Downloading) =
        DownloadItem(
            id = "download", contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie",
            videoId = "tt1", title = "Movie", streamTitle = "Stream", providerName = "Provider",
            fileName = "movie.mp4", status = status, downloadedBytes = bytes,
            createdAtEpochMs = 0L, updatedAtEpochMs = time,
        )

    @Test
    fun restartedDownloadClearsOldSpeedAndStartsFreshEstimate() {
        val tracker = DownloadSpeedTracker()
        tracker.update(listOf(item(0, 1000)))
        tracker.update(listOf(item(10_000, 2000)))
        assertEquals(10_000L, tracker.speeds["download"])

        // The downloader discarded an obsolete partial response and started over.
        tracker.update(listOf(item(0, 2500)))
        assertNull(tracker.speeds["download"])
        tracker.update(listOf(item(1_000, 3500)))
        assertEquals(1_000L, tracker.speeds["download"])
    }

    @Test
    fun backwardsClockClearsSpeedAndReestablishesSample() {
        val tracker = DownloadSpeedTracker()
        tracker.update(listOf(item(0, 10_000)))
        tracker.update(listOf(item(10_000, 11_000)))
        assertEquals(10_000L, tracker.speeds["download"])

        tracker.update(listOf(item(11_000, 1_000)))
        assertNull(tracker.speeds["download"])
        tracker.update(listOf(item(12_000, 2_000)))
        assertEquals(1_000L, tracker.speeds["download"])
    }

    @Test
    fun shortIntervalsAccumulateAndNormalSamplesRemainSmoothed() {
        val tracker = DownloadSpeedTracker()
        tracker.update(listOf(item(0, 1000)))
        tracker.update(listOf(item(100, 1200)))
        assertNull(tracker.speeds["download"])
        tracker.update(listOf(item(500, 1500)))
        assertEquals(1_000L, tracker.speeds["download"])
        tracker.update(listOf(item(2_000, 2000)))
        assertEquals(1_600L, tracker.speeds["download"])
        tracker.update(listOf(item(2_000, 2200, DownloadStatus.Paused)))
        assertNull(tracker.speeds["download"])
    }
}

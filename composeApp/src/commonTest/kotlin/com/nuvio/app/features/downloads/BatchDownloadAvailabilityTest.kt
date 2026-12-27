package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BatchDownloadAvailabilityTest {
    private fun item(id: String, status: DownloadStatus, episode: Int?, title: String = "show") =
        DownloadItem(
            id = id, contentType = if (episode == null) "movie" else "series",
            parentMetaId = title, parentMetaType = if (episode == null) "movie" else "series",
            videoId = id, title = title, seasonNumber = episode?.let { 1 }, episodeNumber = episode,
            streamTitle = "stream", providerName = "provider", fileName = "$id.mkv",
            status = status, createdAtEpochMs = 0, updatedAtEpochMs = 0,
        )

    @Test
    fun `large season preparation traverses downloads at most once`() {
        val records = (1..2000).map { item("other-$it", DownloadStatus.Completed, it, "other") } +
            (1..100).reversed().map { item("target-$it", DownloadStatus.Queued, it) }
        var reads = 0
        val counted = object : AbstractList<DownloadItem>() {
            override val size = records.size
            override fun get(index: Int): DownloadItem {
                reads++
                return records[index]
            }
        }
        val wanted = (1..100).mapTo(linkedSetOf()) { buildLogicalKey("show", 1, it) }

        assertEquals(wanted.associateWith { DownloadStatus.Queued }, batchDownloadStatuses(counted, wanted))
        assertTrue(reads <= records.size, "Read $reads items for ${records.size} downloads")
    }

    @Test
    fun `first nonfailed matching status wins with missing and movie keys`() {
        val records = listOf(
            item("failed", DownloadStatus.Failed, 1),
            item("queued", DownloadStatus.Queued, 1),
            item("completed", DownloadStatus.Completed, 1),
            item("movie", DownloadStatus.Completed, null, " show "),
            item("paused", DownloadStatus.Paused, 2),
            item("other", DownloadStatus.Downloading, 3, "other"),
            item("only-failed", DownloadStatus.Failed, 4),
        )
        val wanted = (1..4).mapTo(linkedSetOf()) { buildLogicalKey("show", 1, it) } + buildLogicalKey("show", null, null)
        val expected = wanted.mapNotNull { key ->
            records.firstOrNull { it.logicalContentKey == key && it.status != DownloadStatus.Failed }
                ?.let { key to it.status }
        }.toMap()
        assertEquals(expected, batchDownloadStatuses(records, wanted))
    }

    @Test
    fun `single title stops after the first matching nonfailed status`() {
        val first = item("movie", DownloadStatus.Completed, null)
        val records = object : AbstractList<DownloadItem>() {
            override val size = 1000
            override fun get(index: Int): DownloadItem {
                check(index == 0) { "A later item cannot affect the first match" }
                return first
            }
        }
        val key = buildLogicalKey("show", null, null)
        assertEquals(mapOf(key to DownloadStatus.Completed), batchDownloadStatuses(records, setOf(key)))
    }

    @Test
    fun `empty request does not read downloads`() {
        val records = object : AbstractList<DownloadItem>() {
            override val size = 10
            override fun get(index: Int): DownloadItem = error("No lookup requested")
        }
        assertTrue(batchDownloadStatuses(records, emptySet()).isEmpty())
    }
}

package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class EpisodeDownloadProjectionHostTest {
    private fun item(index: Int, title: String = "current", type: String = "series") = DownloadItem(
        id = "download-$index", contentType = "series", parentMetaId = title, parentMetaType = type,
        videoId = "$title:1:$index", title = title, streamTitle = "stream", providerName = "demo",
        seasonNumber = 1, episodeNumber = index, fileName = "$index.mkv",
        status = DownloadStatus.Downloading, createdAtEpochMs = index.toLong(), updatedAtEpochMs = index.toLong(),
    )

    @Test
    fun aHundredBadgesDoNotRescanSixHundredGlobalRows() {
        val raw = List(500) { item(it, "other") } + List(100) { item(it + 500) }
        var reads = 0
        val counted = object : AbstractList<DownloadItem>() {
            override val size = raw.size
            override fun get(index: Int): DownloadItem {
                reads++
                return raw[index]
            }
        }
        val projection = projectEpisodeDownloads(counted, "current", "series")
        val index = projection.buildIndex()
        repeat(100) { offset ->
            val number = 500 + offset
            assertSame(raw[number], projection.latest(index.find(1, number, "current:1:$number")?.id))
        }
        assertEquals(600, reads, "Only the one title-projection pass may visit global rows.")
    }

    @Test
    fun progressRefreshesCurrentRowsWithoutChangingMembershipAndOtherTitlesAreEqual() {
        val mine = item(1)
        val other = item(2, "other")
        val initial = projectEpisodeDownloads(listOf(mine, other), "current", "series")
        val unrelated = projectEpisodeDownloads(listOf(mine, other.copy(downloadedBytes = 17)), "current", "series")
        assertEquals(initial, unrelated)
        val changed = mine.copy(downloadedBytes = 9, totalBytes = 100)
        val progress = projectEpisodeDownloads(listOf(changed, other), "current", "series")
        assertEquals(initial.indexKey, progress.indexKey)
        assertSame(changed, progress.latest(initial.buildIndex().find(1, 1, mine.videoId)?.id))
        val queued = projectEpisodeDownloads(listOf(mine.copy(status = DownloadStatus.Queued), other), "current", "series")
        kotlin.test.assertNotEquals(initial.indexKey, queued.indexKey)
    }

    @Test
    fun latestIdLookupIsTypedAndKeepsFirstIdenticalTitleRow() {
        val wrongType = item(1, "current", "anime")
        val wrongTitle = item(1, "other")
        val first = item(1, "current", "TV")
        val later = first.copy(downloadedBytes = 25)
        val projection = projectEpisodeDownloads(listOf(wrongType, wrongTitle, first, later), " current ", "series")
        assertSame(first, projection.latest(projection.buildIndex().find(1, 1, first.videoId)?.id))
        assertNull(projectEpisodeDownloads(listOf(first), "other", "series").latest(first.id))
        assertNull(projectEpisodeDownloads(listOf(first), "", "series").latest(first.id))
        assertNull(projectEpisodeDownloads(listOf(first), "current", "").latest(first.id))
        assertNull(projection.latest(null))
    }

    @Test
    fun sameTitleStatusPreferenceAndAliasesMatchExistingIndex() {
        val complete = item(1).copy(id = "complete", status = DownloadStatus.Completed)
        val queued = item(1).copy(id = "queued", status = DownloadStatus.Queued)
        val running = item(1).copy(id = "running", videoId = "alternate")
        val all = listOf(complete, queued, running)
        val projection = projectEpisodeDownloads(all, "current", "series")
        assertSame(running, projection.latest(projection.buildIndex().find(1, 1, complete.videoId)?.id))
        assertEquals(EpisodeDownloadIndex.build(all, "current", "series").find(1, 1, complete.videoId)?.id,
            projection.buildIndex().find(1, 1, complete.videoId)?.id)
    }
}

package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadQueuePolicyTest {
    private fun item(
        id: String,
        status: DownloadStatus = DownloadStatus.Queued,
        createdAt: Long = 0,
        show: String? = "show",
        episode: Int? = 1,
    ) = DownloadItem(
        id = id,
        contentType = if (episode == null) "movie" else "series",
        parentMetaId = show.orEmpty(),
        parentMetaType = if (episode == null) "movie" else "series",
        videoId = id,
        title = id,
        seasonNumber = episode?.let { 1 },
        episodeNumber = episode,
        streamTitle = "stream",
        providerName = "provider",
        sourceUrl = "https://example.test/video.mkv",
        fileName = "$id.mkv",
        status = status,
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = createdAt,
    )

    @Test fun `network policy blocks starts`() {
        assertFalse(DownloadQueuePolicy(3, 2, 2, false).canStart("show", emptyList()))
    }

    @Test fun `queued items remain queued while network policy disallows downloads`() {
        val queued = listOf(item("first", createdAt = 1), item("second", createdAt = 2))
        assertEquals(null, DownloadQueuePolicy(3, 2, 2, false).nextToStart(queued))
        assertEquals(2, queued.count { it.status == DownloadStatus.Queued })
    }

    @Test fun `total limit blocks starts`() {
        val running = listOf(item("a", DownloadStatus.Downloading), item("b", DownloadStatus.Downloading, show = "other"))
        assertFalse(DownloadQueuePolicy(2, 3, 3, true).canStart("third", running))
    }

    @Test fun `per show limit blocks starts`() {
        assertFalse(DownloadQueuePolicy(4, 1, 3, true).canStart("show", listOf(item("a", DownloadStatus.Downloading))))
    }

    @Test fun `max shows blocks new show`() {
        assertFalse(DownloadQueuePolicy(4, 2, 1, true).canStart("other", listOf(item("a", DownloadStatus.Downloading))))
    }

    @Test fun `movie with null show key may start`() {
        assertTrue(DownloadQueuePolicy(1, 1, 1, true).canStart(null, emptyList()))
    }

    @Test fun `next queued is oldest eligible and skips blocked item`() {
        val items = listOf(
            item("blocked", createdAt = 1, show = "blocked"),
            item("newer", createdAt = 3, show = "active"),
            item("older", createdAt = 2, show = "active"),
            item("running", DownloadStatus.Downloading, show = "active"),
        )
        val policy = DownloadQueuePolicy(3, 2, 1, true)
        assertEquals("older", policy.nextToStart(items)?.id)
    }

    @Test fun `blocked network does not traverse a large queue`() {
        val items = CountingItems(List(1_000) { item("queued-$it", createdAt = it.toLong()) })
        assertEquals(null, DownloadQueuePolicy(3, 2, 2, false).nextToStart(items))
        assertEquals(0, items.reads)
    }

    @Test fun `full download allowance does not traverse queued items`() {
        val items = CountingItems(
            listOf(item("running", DownloadStatus.Downloading)) +
                List(1_000) { item("queued-$it", createdAt = it.toLong()) },
        )
        assertEquals(null, DownloadQueuePolicy(1, 1, 1, true).nextToStart(items))
        assertEquals(1, items.reads)
    }

    @Test fun `selection matches original queue ordering and limits across mixed queues`() {
        val random = kotlin.random.Random(2026)
        repeat(300) {
            val items = List(random.nextInt(0, 100)) { index ->
                item(
                    id = "item-$index",
                    status = DownloadStatus.entries[random.nextInt(DownloadStatus.entries.size)],
                    createdAt = random.nextLong(0, 8),
                    show = listOf("a", "b", "c", null)[random.nextInt(4)],
                    episode = if (random.nextBoolean()) null else random.nextInt(1, 5),
                )
            }.shuffled(random)
            val policy = DownloadQueuePolicy(
                random.nextInt(0, 6), random.nextInt(0, 6), random.nextInt(0, 6), random.nextBoolean(),
            )
            val active = items.filter { it.status == DownloadStatus.Downloading }
            val expected = items.filter { it.status == DownloadStatus.Queued }
                .sortedWith(compareBy<DownloadItem> { it.createdAtEpochMs }
                    .thenBy { it.seasonNumber ?: 0 }
                    .thenBy { it.episodeNumber ?: 0 }
                    .thenBy { it.id })
                .firstOrNull { candidate ->
                    val show = candidate.showKey
                    val activeShows = active.mapNotNull { it.showKey }.toSet()
                    policy.isNetworkAllowed && active.size < policy.maxDownloads &&
                        (show == null || ((show in activeShows || activeShows.size < policy.maxShows) &&
                            active.count { it.showKey == show } < policy.maxEpisodesPerShow))
                }
            assertEquals(expected, policy.nextToStart(items))
        }
    }

    private class CountingItems(private val delegate: List<DownloadItem>) : AbstractList<DownloadItem>() {
        var reads = 0
            private set
        override val size: Int get() = delegate.size
        override fun get(index: Int): DownloadItem {
            reads++
            return delegate[index]
        }
    }

}

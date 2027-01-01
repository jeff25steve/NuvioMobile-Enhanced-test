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
        parentType: String = if (episode == null) "movie" else "series",
    ) = DownloadItem(
        id = id,
        contentType = if (episode == null) "movie" else "series",
        parentMetaId = show.orEmpty(),
        parentMetaType = parentType,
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
        assertFalse(DownloadQueuePolicy(3, 2, 2, false).canStart(item("candidate").showKey, emptyList()))
    }

    @Test fun `queued items remain queued while network policy disallows downloads`() {
        val queued = listOf(item("first", createdAt = 1), item("second", createdAt = 2))
        assertEquals(null, DownloadQueuePolicy(3, 2, 2, false).nextToStart(queued))
        assertEquals(2, queued.count { it.status == DownloadStatus.Queued })
    }

    @Test fun `total limit blocks starts`() {
        val running = listOf(item("a", DownloadStatus.Downloading), item("b", DownloadStatus.Downloading, show = "other"))
        assertFalse(DownloadQueuePolicy(2, 3, 3, true).canStart(item("candidate", show = "third").showKey, running))
    }

    @Test fun `per show limit blocks starts`() {
        assertFalse(DownloadQueuePolicy(4, 1, 3, true).canStart(item("candidate").showKey, listOf(item("a", DownloadStatus.Downloading))))
    }

    @Test fun `max shows blocks new show`() {
        assertFalse(DownloadQueuePolicy(4, 2, 1, true).canStart(item("candidate", show = "other").showKey, listOf(item("a", DownloadStatus.Downloading))))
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

    @Test fun `different typed parents sharing an ID do not consume the same per-show cap`() {
        val running = item("series-running", DownloadStatus.Downloading, show = "shared", parentType = "series")
        val anime = item("anime-queued", show = "shared", parentType = "anime")
        assertEquals(anime, DownloadQueuePolicy(3, 1, 2, true).nextToStart(listOf(running, anime)))
    }

    @Test fun `different typed parents sharing an ID each consume a concurrent-show slot`() {
        val running = item("series-running", DownloadStatus.Downloading, show = "shared", parentType = "series")
        val anime = item("anime-queued", show = "shared", parentType = "anime")
        assertEquals(null, DownloadQueuePolicy(3, 2, 1, true).nextToStart(listOf(running, anime)))
    }

    @Test fun `canonical aliases and whitespace share their exact typed show cap and keep FIFO`() {
        val running = item("series-running", DownloadStatus.Downloading, show = " shared ", parentType = " TV ")
        val blockedAlias = item("oldest-alias", createdAt = 1, show = "shared", parentType = "series")
        val newerAnime = item("newer-anime", createdAt = 3, show = "shared", parentType = "anime")
        val olderOther = item("older-other", createdAt = 2, show = "elsewhere", parentType = "series")
        assertEquals(olderOther, DownloadQueuePolicy(3, 1, 2, true).nextToStart(
            listOf(newerAnime, blockedAlias, running, olderOther),
        ))
    }

    @Test fun `malformed episode types cannot bypass the previous same-parent cap`() {
        val unknown = item("malformed", DownloadStatus.Downloading, show = "shared", parentType = " film ")
        val valid = item("valid", createdAt = 1, show = "shared", parentType = "series")
        val unrelated = item("unrelated", createdAt = 2, show = "other", parentType = "series")
        val policy = DownloadQueuePolicy(3, 1, 2, true)
        assertEquals(unrelated, policy.nextToStart(listOf(unknown, valid, unrelated)))
        // The unknown bucket is a potential distinct show; it cannot admit another typed show at the cap.
        assertEquals(null, DownloadQueuePolicy(3, 2, 1, true).nextToStart(listOf(unknown, valid)))
        val unsupported = item("unknown-type", show = "shared", parentType = "other")
        val known = item("known-series", DownloadStatus.Downloading, show = "shared", parentType = "series")
        assertEquals(null, policy.nextToStart(listOf(known, unsupported)))
        assertEquals(unrelated, policy.nextToStart(listOf(known, unsupported.copy(createdAtEpochMs = 0), unrelated)))

        val runningSeries = item("series", DownloadStatus.Downloading, show = "shared", parentType = "series")
        val runningAnime = item("anime", DownloadStatus.Downloading, show = "shared", parentType = "anime")
        val unknownQueued = item("unknown-queued", show = "shared", parentType = "")
        val validQueued = item("valid-queued", show = "shared", parentType = "series")
        val twoPerShow = DownloadQueuePolicy(4, 2, 3, true)
        assertEquals(validQueued, twoPerShow.nextToStart(listOf(runningSeries, runningAnime, unknownQueued, validQueued)))

        val anotherKnownType = item("another-known", show = "shared", parentType = "anime")
        assertEquals(null, twoPerShow.nextToStart(listOf(runningSeries, unknown, anotherKnownType)))
    }

    @Test fun `blank parent and standalone movie retain global-only allowance`() {
        val running = item("running", DownloadStatus.Downloading, show = "one")
        val missingParent = item("blank", show = "   ")
        val movie = item("movie", show = "one", episode = null)
        val policy = DownloadQueuePolicy(3, 1, 1, true)
        assertEquals(null, missingParent.showKey)
        assertEquals(null, movie.showKey)
        assertTrue(policy.canStart(missingParent.showKey, listOf(running)))
        assertTrue(policy.canStart(movie.showKey, listOf(running)))
        assertEquals(null, DownloadQueuePolicy(1, 1, 1, true).nextToStart(listOf(running, missingParent, movie)))
    }

    @Test fun `mixed typed and ambiguous queues match conservative independent FIFO oracle`() {
        val random = kotlin.random.Random(91)
        val types = listOf("series", " TV ", "anime", "movie", " film ", "", "show", "tvshow", "tv show", "other")
        val parents = listOf("a", " a ", "b", "c", "", "   ")
        fun key(row: DownloadItem): Pair<String, String?>? {
            if (!row.isEpisode || row.parentMetaId.isBlank()) return null
            val type = when (val normalized = row.parentMetaType.trim().lowercase()) {
                "series", "anime" -> normalized
                "tv", "show", "tvshow", "tv show" -> "series"
                else -> null
            }
            return row.parentMetaId.trim() to type
        }
        repeat(300) {
            val runningCount = random.nextInt(0, 6)
            val rows = List(45) { index ->
                item(
                    id = "mixed-$index",
                    status = if (index < runningCount) DownloadStatus.Downloading else listOf(
                        DownloadStatus.Queued, DownloadStatus.Paused, DownloadStatus.Failed, DownloadStatus.Completed,
                    ).random(random),
                    createdAt = random.nextLong(0, 8),
                    show = parents.random(random),
                    episode = if (random.nextBoolean()) null else random.nextInt(1, 5),
                    parentType = types.random(random),
                )
            }.shuffled(random)
            val policy = DownloadQueuePolicy(random.nextInt(0, 6), random.nextInt(0, 6), random.nextInt(0, 6), random.nextBoolean())
            val active = rows.filter { it.status == DownloadStatus.Downloading }
            val activeKeys = active.mapNotNull(::key)
            fun eligible(row: DownloadItem): Boolean {
                if (!policy.isNetworkAllowed || active.size >= policy.maxDownloads) return false
                val candidate = key(row) ?: return true
                if (candidate !in activeKeys && activeKeys.distinct().size >= policy.maxShows) return false
                val sameParent = activeKeys.filter { it.first == candidate.first }
                val ambiguous = candidate.second == null || sameParent.any { it.second == null }
                val count = if (ambiguous) sameParent.size else sameParent.count { it == candidate }
                return count < policy.maxEpisodesPerShow
            }
            val queued = rows.filter { it.status == DownloadStatus.Queued }
            queued.forEach { row -> assertEquals(eligible(row), policy.canStart(row.showKey, active)) }
            val expected = queued.sortedWith(compareBy<DownloadItem> { it.createdAtEpochMs }
                .thenBy { it.seasonNumber ?: 0 }.thenBy { it.episodeNumber ?: 0 }.thenBy { it.id })
                .firstOrNull(::eligible)
            assertEquals(expected, policy.nextToStart(rows))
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

package com.nuvio.app.features.debrid

import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamClientResolve
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamDebridCacheStatus
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DirectDebridStreamPreparerTest {

    @Test
    fun `a batch with no eligible streams skips the autoplay scan`() {
        val uncached = StreamItem(name = "1080p", infoHash = "hash", addonId = "addon:test", addonName = "Addon")
        val streams = CountingStreams(List(10) { uncached })
        val selected = DirectDebridStreamPreparer.prioritizeCandidates(
            streams = streams,
            limit = 2,
            playerSettings = PlayerSettingsUiState(
                streamAutoPlayMode = StreamAutoPlayMode.REGEX_MATCH,
                streamAutoPlayRegex = "2160p",
            ),
            installedAddonNames = emptySet(),
        )

        assertTrue(selected.isEmpty())
        assertEquals(streams.size, streams.reads)
    }

    @Test
    fun `preparation stops when autoplay and enough distinct matches are known`() {
        val first = directDebridStream("1080p WEB", "hash-1")
        val duplicate = directDebridStream("1080p duplicate", "HASH-1")
        val second = directDebridStream("1080p next", "hash-2")
        val prefix = listOf(first, duplicate, second)
        val streams = CountingStreams(prefix + List(97) { first })
        val selected = DirectDebridStreamPreparer.prioritizeCandidates(
            streams = streams,
            limit = 2,
            playerSettings = PlayerSettingsUiState(
                streamAutoPlayMode = StreamAutoPlayMode.REGEX_MATCH,
                streamAutoPlayRegex = "1080p",
            ),
            installedAddonNames = emptySet(),
        )

        assertEquals(listOf(first, second), selected)
        assertTrue(streams.lastRead < prefix.size, "Unneeded stream read at index ${streams.lastRead}")
    }

    @Test
    fun `a later autoplay match promotes the first row with that preparation key`() {
        val fallback = directDebridStream("720p", "fallback")
        val original = directDebridStream("720p", "hash")
        val match = directDebridStream("1080p", "other").copy(addonName = "Excluded")
        val duplicate = directDebridStream("1080p", "HASH")
        fun prepare(limit: Int) = DirectDebridStreamPreparer.prioritizeCandidates(
            streams = listOf(fallback, match, original, duplicate),
            limit = limit,
            playerSettings = PlayerSettingsUiState(
                streamAutoPlayMode = StreamAutoPlayMode.REGEX_MATCH,
                streamAutoPlayRegex = "1080p",
                streamAutoPlaySelectedAddons = setOf("Addon"),
            ),
            installedAddonNames = setOf("Addon", "Excluded"),
        )

        assertEquals(listOf(original, match, fallback), prepare(3))
        assertEquals(listOf(original), prepare(1))
        assertTrue(prepare(0).isEmpty())
    }

    @Test
    fun `invalid regex preserves display order across cached torrent and direct rows`() {
        val cached = StreamItem(
            name = "1080p",
            infoHash = "a".repeat(40),
            addonId = "addon:test",
            addonName = "Addon",
            debridCacheStatus = StreamDebridCacheStatus(
                providerId = DebridProviders.TORBOX_ID,
                providerName = "TorBox",
                state = StreamDebridCacheState.CACHED,
            ),
        )
        val direct = directDebridStream("2160p", "hash-2")
        val distinctName = cached.copy(name = "other")
        val selected = DirectDebridStreamPreparer.prioritizeCandidates(
            streams = listOf(cached, cached.copy(infoHash = "A".repeat(40)), direct, distinctName),
            limit = 3,
            playerSettings = PlayerSettingsUiState(
                streamAutoPlayMode = StreamAutoPlayMode.REGEX_MATCH,
                streamAutoPlayRegex = "[",
            ),
            installedAddonNames = emptySet(),
        )

        assertEquals(listOf(cached, direct, distinctName), selected)
    }

    @Test
    fun `prioritizes autoplay direct debrid match before display order`() {
        val first = directDebridStream(name = "1080p", infoHash = "hash-1")
        val autoPlayMatch = directDebridStream(name = "2160p WEB", infoHash = "hash-2")
        val remaining = directDebridStream(name = "720p", infoHash = "hash-3")

        val selected = DirectDebridStreamPreparer.prioritizeCandidates(
            streams = listOf(first, autoPlayMatch, remaining),
            limit = 2,
            playerSettings = PlayerSettingsUiState(
                streamAutoPlayMode = StreamAutoPlayMode.REGEX_MATCH,
                streamAutoPlayRegex = "2160p",
            ),
            installedAddonNames = emptySet(),
        )

        assertEquals(listOf(autoPlayMatch, first), selected)
    }

    @Test
    fun `skips already resolved and duplicate direct debrid candidates`() {
        val unresolved = directDebridStream(name = "1080p", infoHash = "hash-1")
        val duplicate = directDebridStream(name = "1080p Duplicate", infoHash = "HASH-1")
        val alreadyResolved = directDebridStream(
            name = "2160p",
            infoHash = "hash-2",
            url = "https://example.com/ready.mp4",
        )

        val selected = DirectDebridStreamPreparer.prioritizeCandidates(
            streams = listOf(unresolved, duplicate, alreadyResolved),
            limit = 5,
            playerSettings = PlayerSettingsUiState(),
            installedAddonNames = emptySet(),
        )

        assertEquals(listOf(unresolved), selected)
    }

    private class CountingStreams(private val rows: List<StreamItem>) : AbstractList<StreamItem>() {
        var reads = 0
        var lastRead = -1
        override val size get() = rows.size
        override fun get(index: Int): StreamItem {
            reads++
            lastRead = maxOf(lastRead, index)
            return rows[index]
        }
    }

    private fun directDebridStream(
        name: String,
        infoHash: String,
        url: String? = null,
    ): StreamItem =
        StreamItem(
            name = name,
            url = url,
            addonName = "Addon",
            addonId = "addon:test",
            clientResolve = StreamClientResolve(
                type = "debrid",
                service = DebridProviders.TORBOX_ID,
                isCached = true,
                infoHash = infoHash,
                fileIdx = 1,
                filename = "video.mkv",
            ),
        )
}

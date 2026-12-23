package com.nuvio.app.features.watchprogress

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WatchProgressDiskEntryPartitionTest {
    @Test
    fun mixedPayloadPreservesOrderWithinNormalAndLiveTvPartitions() {
        val normalA = entry("movie-a")
        val liveA = entry("live-a", providerName = "Live TV")
        val normalB = entry("movie-b")
        val liveB = entry("live-b", providerAddonId = "live-tv")
        val input = listOf(normalA, liveA, normalB, liveB)

        val result = partitionWatchProgressDiskEntries(input)

        assertEquals(listOf(normalA, normalB), result.progressEntries)
        assertEquals(listOf(liveA, liveB), result.liveTvEntries)
        assertEquals(input, listOf(result.progressEntries[0], result.liveTvEntries[0], result.progressEntries[1], result.liveTvEntries[1]))
    }

    @Test
    fun allNormalPayloadLeavesLiveTvPartitionEmpty() {
        val entries = listOf(entry("movie-a"), entry("movie-b"))

        val result = partitionWatchProgressDiskEntries(entries)

        assertEquals(entries, result.progressEntries)
        assertSame(entries, result.progressEntries)
        assertTrue(result.liveTvEntries.isEmpty())
    }

    @Test
    fun allLiveTvPayloadLeavesNormalPartitionEmpty() {
        val entries = listOf(
            entry("live-a", providerName = "Live TV"),
            entry("live-b", providerAddonId = "live-tv"),
        )

        val result = partitionWatchProgressDiskEntries(entries)

        assertTrue(result.progressEntries.isEmpty())
        assertEquals(entries, result.liveTvEntries)
    }

    @Test
    fun emptyPayloadProducesTwoEmptyPartitions() {
        val result = partitionWatchProgressDiskEntries(emptyList())

        assertTrue(result.progressEntries.isEmpty())
        assertTrue(result.liveTvEntries.isEmpty())
    }

    private fun entry(
        id: String,
        providerName: String? = null,
        providerAddonId: String? = null,
    ) = WatchProgressEntry(
        contentType = "movie",
        parentMetaId = id,
        parentMetaType = "movie",
        videoId = id,
        title = id,
        lastPositionMs = 1_000L,
        durationMs = 10_000L,
        lastUpdatedEpochMs = 1L,
        providerName = providerName,
        providerAddonId = providerAddonId,
    )
}

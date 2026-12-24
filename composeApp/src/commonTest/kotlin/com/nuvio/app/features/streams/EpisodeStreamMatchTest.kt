package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class EpisodeStreamMatchTest {
    private fun stream(filename: String?, hash: String?, group: String = "group") = StreamItem(
        addonId = "addon:test",
        addonName = "Test",
        behaviorHints = StreamBehaviorHints(bingeGroup = group, filename = filename),
        infoHash = hash,
    )

    @Test
    fun filenameWinsOverEarlierHashAndFirstTieIsStable() {
        val hash = stream(null, "ABC")
        val precise = stream("show.S02E03.mkv", null)
        val rows = listOf(
            AddonStreamGroup("A", "A", listOf(stream("show.S02E03.mkv", "ABC", "other"), hash)),
            AddonStreamGroup("B", "B", listOf(precise, precise.copy())),
        )
        assertSame(precise, rows.preferredEpisodeStream("group", "SHOW.S02E03.MKV", "abc"))
        assertSame(hash, rows.preferredEpisodeStream("group", "unmatched", "abc"))
        assertSame(hash, rows.preferredEpisodeStream("group", null, "abc"))
        assertNull(rows.preferredEpisodeStream("group", null, null))
        assertNull(rows.preferredEpisodeStream("group", " ", null))
    }

    @Test
    fun singleScanAndImmediateExitAfterPreciseMatch() {
        var reads = 0
        val rows = object : AbstractList<StreamItem>() {
            override val size = 100
            override fun get(index: Int): StreamItem {
                reads++
                return stream("episode$index", "torrent")
            }
        }
        val groups = listOf(AddonStreamGroup("A", "A", rows))
        groups.preferredEpisodeStream("group", "missing", "torrent")
        assertEquals(100, reads)
        reads = 0
        groups.preferredEpisodeStream("group", "episode1", "torrent")
        assertEquals(2, reads)
    }

    @Test
    fun targetRespectsEpisodeFormatsAndUnnumberedFiles() {
        assertEquals("Show.S02E03.mkv", FilenameEpisodeMatcher.target("Show.S01E12.mkv", 2, 3))
        assertEquals("2x03.mkv", FilenameEpisodeMatcher.target("1x12.mkv", 2, 3))
        assertEquals("EP.003.mkv", FilenameEpisodeMatcher.target("EP.012.mkv", null, 3))
        assertEquals("Movie.mkv", FilenameEpisodeMatcher.target("Movie.mkv", null, null))
    }

    @Test
    fun spacedEpisodeMarkerPreservesPreciseFilenameMatch() {
        val expected = FilenameEpisodeMatcher.target("Show.s 01 E 09.mkv", 2, 3)
        assertEquals("Show.s 02 E 03.mkv", expected)
        val earlierHash = stream("Show.s 02 E 02.mkv", "ABC")
        val precise = stream("Show.s 02 E 03.mkv", null)
        val rows = listOf(AddonStreamGroup("A", "A", listOf(earlierHash, precise)))
        assertSame(precise, rows.preferredEpisodeStream("group", expected, "abc"))
    }

    @Test
    fun missingTargetEpisodeDoesNotInventEpisodeZero() {
        val filename = "Show.S01E12.mkv"
        assertEquals(filename, FilenameEpisodeMatcher.target(filename, 2, null))
        assertEquals(filename, FilenameEpisodeMatcher.target(filename, null, null))
        assertEquals("Show.S01E00.mkv", FilenameEpisodeMatcher.target(filename, 1, 0))
    }
}

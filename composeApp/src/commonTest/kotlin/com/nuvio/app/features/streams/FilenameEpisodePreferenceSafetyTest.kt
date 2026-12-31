package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FilenameEpisodePreferenceSafetyTest {
    @Test
    fun multiEpisodeAndRangeNamesDoNotGenerateAPartialReplacement() {
        for (filename in listOf(
            "Show.S01E02-E03.mkv",
            "Show.S01E02E03.mkv",
            "Show.S01E02-03.mkv",
            "Show.S01E02.S01E03.mkv",
            "Show.S01E02.E03.mkv",
            "Show.S01E02_E03.mkv",
            "Show.S01E02 to 03.mkv",
            "Show.1x02-03.mkv",
            "Show.EP.012-013.mkv",
        )) {
            assertNull(FilenameEpisodeMatcher.target(filename, 1, 4), filename)
        }
    }

    @Test
    fun oversizedOrEmbeddedCoordinatesAreNotSingleEpisodeEvidence() {
        for (filename in listOf(
            "Show.S01E02000.mkv", "Show.S0001E02.mkv",
            "Show.AS01E02B.mkv", "Show.1x02000.mkv", "Show.EP.01234.mkv",
        )) {
            assertNull(FilenameEpisodeMatcher.target(filename, 1, 4), filename)
        }
    }

    @Test
    fun unlabelledFileNeverSynthesizesKnownEpisodePreference() {
        assertNull(FilenameEpisodeMatcher.target("episode.mkv", 1, 4))
        assertEquals("Movie.mkv", FilenameEpisodeMatcher.target("Movie.mkv", null, null))
    }

    @Test
    fun existingSingleEpisodeSyntaxAndUnknownTargetArePreserved() {
        assertEquals("Show.s 02 E 03.mkv", FilenameEpisodeMatcher.target("Show.s 01 E 09.mkv", 2, 3))
        assertEquals("2x03.mkv", FilenameEpisodeMatcher.target("1x12.mkv", 2, 3))
        assertEquals("EP.003.mkv", FilenameEpisodeMatcher.target("EP.012.mkv", null, 3))
        assertEquals("Show.S01E00.mkv", FilenameEpisodeMatcher.target("Show.S01E01.mkv", 1, 0))
        assertEquals("Show.S01E01.mkv", FilenameEpisodeMatcher.target("Show.S01E01.mkv", 1, 1))
        assertEquals("Show.S01E01.mkv", FilenameEpisodeMatcher.target("Show.S01E01.mkv", 1, null))
    }
    @Test
    fun onlyACompleteExplicitSeasonEpisodeLabelCanDenyTheEarlyShortcut() {
        assertFalse(FilenameEpisodeMatcher.allowsEarlyPreference("Show.S01E02.mkv", 1, 3))
        assertFalse(FilenameEpisodeMatcher.allowsEarlyPreference("Show.S01E03.mkv", 2, 3))
        assertTrue(FilenameEpisodeMatcher.allowsEarlyPreference("Show.s 01 E 03.mkv", 1, 3))
        assertTrue(FilenameEpisodeMatcher.allowsEarlyPreference("Show.S00E00.mkv", 0, 0))
        for (filename in listOf(
            null, "", "episode.mkv", "Show.S01E02-E03.mkv", "Show.S01E02E03.mkv",
            "Show.S01E02_E03.mkv", "Show.S01E02 to 03.mkv",
            "éS01E02.mkv", "S01E02é.mkv", "作品S01E02.mkv", "S01E02٣.mkv",
            "Show.S01E02000.mkv", "Show.1x02.mkv", "Show.EP.012.mkv",
            "Show.S01E02.mkv" + "x".repeat(4096),
        )) {
            assertTrue(FilenameEpisodeMatcher.allowsEarlyPreference(filename, 1, 3), filename.orEmpty())
        }
        assertTrue(FilenameEpisodeMatcher.allowsEarlyPreference("Show.S01E02.mkv", null, 3))
        assertTrue(FilenameEpisodeMatcher.allowsEarlyPreference("Show.S01E02.mkv", 1, null))
        assertNull(FilenameEpisodeMatcher.target("Show.S01E02.mkv" + "x".repeat(4096), 1, 3))
        assertEquals("Show.S01E03.1920x1080.mkv", FilenameEpisodeMatcher.target("Show.S01E02.1920x1080.mkv", 1, 3))
        assertEquals("Show.S01E03-1080p.mkv", FilenameEpisodeMatcher.target("Show.S01E02-1080p.mkv", 1, 3))
    }

    @Test
    fun persistedHashShortcutSkipsExplicitWrongEpisodeButKeepsUnknownFallback() {
        val wrong = stream("Show.S01E02.mkv", "torrent")
        val correct = stream("Show.S01E03.mkv", "torrent")
        val unknown = stream("episode.mkv", "torrent")
        val rows = listOf(AddonStreamGroup("Test", "addon:test", listOf(wrong, correct)))
        assertSame(wrong, rows.preferredEpisodeStream("group", null, "torrent"))
        assertSame(correct, rows.preferredEpisodeStream("group", null, "torrent") {
            it.allowsEarlyEpisodePreference(1, 3)
        })
        assertNull(listOf(AddonStreamGroup("Test", "addon:test", listOf(wrong)))
            .preferredEpisodeStream("group", null, "torrent") { it.allowsEarlyEpisodePreference(1, 3) })
        assertSame(unknown, listOf(AddonStreamGroup("Test", "addon:test", listOf(wrong, unknown)))
            .preferredEpisodeStream("group", null, "torrent") { it.allowsEarlyEpisodePreference(1, 3) })
    }

    @Test
    fun earlyBingeGroupSelectionAndRetryCohortPreserveOrderAndUnknownEvidence() {
        val wrong = stream("Show.S01E02.mkv", "torrent")
        val ambiguous = stream("Show.S01E02-E03.mkv", "torrent")
        val correct = stream("Show.S01E03.mkv", "torrent")
        val other = stream("Show.S01E03.mkv", "torrent", group = "other")
        val candidates = listOf(wrong, ambiguous, correct, other)
        assertEquals(listOf(ambiguous, correct), candidates.asSequence()
            .forEarlyBingeGroupEpisodePreference(" group ", 1, 3).toList())
        assertEquals(listOf(ambiguous, correct, other), candidates.filter { it.allowsEarlyEpisodePreference(1, 3) })
        assertEquals(listOf(wrong, ambiguous, correct), candidates.asSequence()
            .forEarlyBingeGroupEpisodePreference("group", 1, null).toList())
        assertTrue(candidates.asSequence().forEarlyBingeGroupEpisodePreference(null, 1, 3).none())
    }

    private fun stream(filename: String?, hash: String?, group: String = "group") = StreamItem(
        addonId = "addon:test",
        addonName = "Test",
        behaviorHints = StreamBehaviorHints(bingeGroup = group, filename = filename),
        infoHash = hash,
    )
}

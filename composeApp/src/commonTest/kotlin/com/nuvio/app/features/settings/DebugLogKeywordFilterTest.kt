package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogEntry
import com.nuvio.app.core.logging.InAppLogLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DebugLogKeywordFilterTest {
    private fun entry(line: String, message: String = line) =
        InAppLogEntry("00:00:00", InAppLogLevel.Info, "Test", "App", message, line)

    @Test
    fun blankQueryPreservesExactLatestVisibleWindowAndOrdering() {
        val entries = (0..510).map { entry("line $it") }
        val visible = visibleDebugLogMatches(entries, "  ")
        assertEquals(entries.takeLast(500), visible)
        assertSame(entries[11], visible.first())
        assertSame(entries.last(), visible.last())
    }

    @Test
    fun matchesLiteralDisplayedLinesOnlyIgnoringCaseAndNotRawMessage() {
        val hiddenMessage = entry("ordinary visible line", "private-error")
        val first = entry("Provider [401] Unauthorized")
        val second = entry("OTHER [401] RESPONSE")
        val notLiteral = entry("Provider 401 no brackets")
        val entries = listOf(hiddenMessage, first, notLiteral, second)
        val results = visibleDebugLogMatches(entries, " [401] ")
        assertEquals(listOf(first, second), results)
        assertSame(first, results.first())
        assertEquals(emptyList(), visibleDebugLogMatches(entries, "private-error"))
        assertEquals(listOf(first), visibleDebugLogMatches(entries, "uNaUtHoRiZeD"))
    }

    @Test
    fun searchingNeverExposesOlderLinesOutsideTheVisibleCap() {
        val older = entry("unique older match")
        val entries = listOf(older) + (1..500).map { entry("visible $it") }
        assertEquals(emptyList(), visibleDebugLogMatches(entries, "unique older match"))
        assertEquals(500, visibleDebugLogMatches(entries, "visible").size)
    }

    @Test
    fun keywordBoundRejectsControlAndDoesNotSplitSurrogatePair() {
        assertEquals(128, boundedDebugLogKeyword("a".repeat(5_000)).length)
        assertEquals("abcd", boundedDebugLogKeyword("ab\r\n\u0000cd"))
        assertEquals("x".repeat(127), boundedDebugLogKeyword("x".repeat(127) + "🎬"))
    }

    @Test
    fun boundedMatcherAgreesWithStandardLiteralCaseIgnoringSearch() {
        val stems = listOf("abcdefgh", "IIIIiiii", "İıiIİıiI", "ΣσςΣσςΣσ",
            "ÉéÅåßſKK", "𐐀𐐨𐐀𐐨", "aaaaaaaabaaaa")
        val lines = stems.flatMap { stem ->
            listOf(entry("prefix-$stem-suffix"), entry(stem.uppercase()), entry(stem.lowercase()),
                entry(stem.repeat(10)), entry("a".repeat(1_000)))
        }
        val queries = stems.flatMap { stem -> listOf(stem, stem.lowercase(), stem.uppercase(), stem + "z") }
        for (query in queries) {
            assertEquals(lines.filter { it.line.contains(query, ignoreCase = true) },
                visibleDebugLogMatches(lines, query), "Literal matcher differs for synthetic case")
        }
        val repeated = entry("a".repeat(2_000))
        assertTrue(visibleDebugLogMatches(listOf(repeated), "a".repeat(127) + "b").isEmpty())
    }

    @Test
    fun staleCopyCannotExportClearedOrReplacedEntriesButAppendIsAllowed() {
        val a = entry("a")
        val b = entry("b")
        val displayed = listOf(a, b)
        assertTrue(debugLogCopyEntriesStillRetained(displayed, listOf(entry("before"), a, b, entry("after"))))
        assertFalse(debugLogCopyEntriesStillRetained(displayed, listOf(a.copy(), b.copy())))
        assertFalse(debugLogCopyEntriesStillRetained(displayed, emptyList()))
        assertFalse(debugLogCopyEntriesStillRetained(displayed, listOf(b, a)))
        assertFalse(debugLogCopyEntriesStillRetained(emptyList(), listOf(a)))
    }
}

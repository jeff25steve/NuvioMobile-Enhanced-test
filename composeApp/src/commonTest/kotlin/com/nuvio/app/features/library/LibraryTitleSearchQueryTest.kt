package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LibraryTitleSearchQueryTest {
    private fun item(id: String, name: String, releaseInfo: String? = null, type: String = "movie") =
        LibraryItem(id, type, name, releaseInfo = releaseInfo, savedAtEpochMs = 0)

    private fun year(item: LibraryItem): Int? =
        Regex("""\d{4}""").find(item.releaseInfo.orEmpty())?.value?.toIntOrNull()

    private fun search(items: List<LibraryItem>, query: String, eligible: (LibraryItem) -> Boolean = { true }) =
        LibraryTitleSearchQuery(query).filter(items, { it }, ::year, eligible)

    @Test
    fun literalResultsRemainAndFoldOnlyConservativeTitleDifferences() {
        val items = listOf(
            item("accent", "Amélie"), item("ascii", "Amelie returns"),
            item("punctuation", "Spider-Man"), item("compat", "Ｓｐｉｄｅｒ　Ｍａｎ"),
            item("spaces", "Spider  Man"), item("different", "Spiderman"),
            item("nonlatin", "七人の侍"),
        )
        assertEquals(listOf("accent", "ascii"), search(items, "Amelie").map { it.id })
        assertEquals(listOf("accent", "ascii"), search(items, "Amélie").map { it.id })
        assertEquals(listOf("punctuation", "compat", "spaces"), search(items, "spider man").map { it.id })
        assertEquals(listOf("nonlatin"), search(items, "七人").map { it.id })
        assertEquals(listOf("different"), search(items, "spiderman").map { it.id })
    }

    @Test
    fun yearQualifierUsesStoredYearOnlyAndPreservesNumericTitles() {
        val first = item("older", "Dune", "1984")
        val second = item("correct", "Dune", "2021")
        val unknown = item("unknown", "Dune")
        val series = item("series", "Dune: Prophecy", "2024–2025", "series")
        val literal = item("literal", "Blade Runner 2049", "2017")
        val unrelatedYear = item("unrelated", "Blade Runner", "2049")
        val numeric = item("numeric", "1917", "2019")
        val items = listOf(first, unknown, second, series, literal, unrelatedYear, numeric)

        assertEquals(listOf(second), search(items, "Dune 2021"))
        assertEquals(listOf(second), search(items, "Dune (2021)"))
        assertEquals(listOf(series), search(items, "Dune 2024"))
        assertTrue(search(items, "Dune 2025").isEmpty())
        assertEquals(listOf(literal), search(items, "Blade Runner 2049"))
        assertEquals(listOf(numeric), search(items, "1917"))
        assertTrue(search(items, "2021").isEmpty())
        assertTrue(search(items, "Dune 9999").isEmpty())
    }

    @Test
    fun titleTextPriorityIsDecidedWithinEligibleRowsAndOrderIsUnchanged() {
        val literal = item("literal", "Dune 2021", "2020")
        val matchingYear = item("year", "Dune", "2021")
        val foldedText = item("folded", "Düne-2021", "2022")
        val items = listOf(matchingYear, literal, foldedText)
        assertEquals(listOf(literal, foldedText), search(items, "Dune 2021"))
        assertEquals(listOf(matchingYear), search(items, "Dune 2021") { it.id == "year" })
        assertSame(matchingYear, search(items, "Dune 2021") { it.id == "year" }.single())
    }

    @Test
    fun ordinaryTitleSearchDoesNotCheckUnrelatedWatchedRows() {
        val items = (0 until 1_000).map { item(it.toString(), "Title $it", "2024") }
        var checks = 0
        val result = search(items, "Title 99") { checks++; it.id == "99" }
        assertEquals(11, checks)
        assertEquals(listOf("99"), result.map { it.id })
    }

    @Test
    fun qualifiedYearOnlyReadsReleaseFactsForMatchingTitleCandidates() {
        val target = item("dune", "Dune", "2021")
        val unrelated = List(1_000) { item("other-$it", "Other title $it", "2021") }
        var reads = 0
        val result = LibraryTitleSearchQuery("Dune 2021").filter(unrelated + target, { it }, {
            reads++
            year(it)
        })
        assertEquals(1, reads)
        assertSame(target, result.single())
    }

    @Test
    fun punctuationOnlyAndOversizedInputsKeepExistingLiteralBehavior() {
        val query = LibraryTitleSearchQuery("?")
        assertTrue(query.titleMatches("Why?"))
        assertFalse(query.titleMatches("Why"))
        val huge = "x".repeat(300)
        val longQuery = LibraryTitleSearchQuery(huge)
        assertTrue(longQuery.titleMatches("prefix $huge"))
        assertFalse(longQuery.titleMatches("x"))
        assertTrue(LibraryTitleSearchQuery(" ").isEmpty)
    }
}

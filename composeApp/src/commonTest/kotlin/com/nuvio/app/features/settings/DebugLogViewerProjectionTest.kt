package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogEntry
import com.nuvio.app.core.logging.InAppLogLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.random.Random

class DebugLogViewerProjectionTest {
    private fun entry(id: Int, category: String = "Player", level: InAppLogLevel = InAppLogLevel.Info) =
        InAppLogEntry("time", level, category, category, "message $id", "time [${level.label}] [$category] message $id")

    @Test fun exactCategoryCountAndLimitedOrderedWindowMatchExistingProjection() {
        val random = Random(21)
        val categories = listOf("Player", "Network", "Metadata", "Addon", "Streams", "App")
        val levels = InAppLogLevel.entries
        val memo = DebugLogViewerMemo()
        repeat(400) { run ->
            val rows = List(random.nextInt(0, 3_001)) { entry(it, categories.random(random), levels.random(random)) }
            val category = (categories + listOf(DEBUG_LOG_ALL_FILTER_VALUE, "missing")).random(random)
            val level = (levels.map { it.label } + DEBUG_LOG_ALL_FILTER_VALUE).random(random)
            val expectedCategories = buildList {
                add(DEBUG_LOG_ALL_FILTER_VALUE)
                addAll(rows.map { it.category }.distinct().sorted())
                if (category != DEBUG_LOG_ALL_FILTER_VALUE && category !in this) add(category)
            }
            val expected = rows.filter { (category == DEBUG_LOG_ALL_FILTER_VALUE || it.category == category) &&
                (level == DEBUG_LOG_ALL_FILTER_VALUE || it.level.label == level) }
            val actual = memo.project(rows, category, level)
            assertEquals(expectedCategories, actual.categoryOptions, "categories $run")
            assertEquals(expected.size, actual.filteredCount, "count $run")
            assertEquals(expected.takeLast(500), actual.entries, "window $run")
            expected.takeLast(500).zip(actual.entries).forEach { (a, b) -> assertSame(a, b) }
        }
    }

    @Test fun unrelatedLogsAndOrdinaryRecompositionReuseExactVisibleWindowAndText() {
        val rows = List(3_000) { entry(it, if (it % 5 == 0) "Player" else "Network") }
        val memo = DebugLogViewerMemo()
        val first = memo.project(rows, "Player", DEBUG_LOG_ALL_FILTER_VALUE)
        val text = memo.textFor(first.entries)
        assertTrue(first === memo.project(rows, "Player", DEBUG_LOG_ALL_FILTER_VALUE))
        val appended = rows.drop(1) + entry(3_000, "Network")
        val second = memo.project(appended, "Player", DEBUG_LOG_ALL_FILTER_VALUE)
        // The evicted entry was outside the last 500 matching rows, so the visible window is exact.
        assertSame(first.entries, second.entries)
        assertSame(text, memo.textFor(second.entries))
        assertEquals(first.filteredCount - 1, second.filteredCount)
    }

    @Test fun equalValueReplacementAndClearDoNotReuseOldRowIdentity() {
        val firstRow = entry(1)
        val memo = DebugLogViewerMemo()
        val first = memo.project(listOf(firstRow), DEBUG_LOG_ALL_FILTER_VALUE, DEBUG_LOG_ALL_FILTER_VALUE)
        val replacement = firstRow.copy()
        val second = memo.project(listOf(replacement), DEBUG_LOG_ALL_FILTER_VALUE, DEBUG_LOG_ALL_FILTER_VALUE)
        assertNotSame(first.entries, second.entries)
        assertSame(replacement, second.entries.single())
        assertFalse(debugLogViewerEntriesStillRetained(first.entries, listOf(replacement)))
        assertTrue(debugLogViewerEntriesStillRetained(second.entries, listOf(replacement, entry(2))))
        memo.clear()
        val empty = memo.project(emptyList(), DEBUG_LOG_ALL_FILTER_VALUE, DEBUG_LOG_ALL_FILTER_VALUE)
        assertEquals(0, empty.filteredCount)
        assertEquals("", memo.textFor(empty.entries))
        assertFalse(debugLogViewerEntriesStillRetained(second.entries, emptyList()))
    }

    @Test fun filteredWindowNeverRevealsOlderOrOtherCategoryRowsAndLevelChangesRefresh() {
        val rows = List(900) { entry(it, "Player", if (it % 2 == 0) InAppLogLevel.Info else InAppLogLevel.Error) }
        val memo = DebugLogViewerMemo()
        val all = memo.project(rows, "Player", DEBUG_LOG_ALL_FILTER_VALUE)
        assertEquals(900, all.filteredCount)
        assertEquals(rows[400], all.entries.first())
        val errors = memo.project(rows, "Player", "Error")
        assertEquals(450, errors.filteredCount)
        assertEquals(rows[1], errors.entries.first())
        assertTrue(errors.entries.all { it.level == InAppLogLevel.Error })
        assertFalse(debugLogViewerEntriesStillRetained(errors.entries, rows.takeLast(100)))
    }
}

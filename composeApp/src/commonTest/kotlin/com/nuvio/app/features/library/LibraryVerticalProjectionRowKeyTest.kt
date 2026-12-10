package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryVerticalProjectionRowKeyTest {
    @Test
    fun firstEntryAtRowUsesTheDirectRowStartIndex() {
        val entries = (0 until 5).map { index -> entry("item-$index") }
        val projection = projection(entries)

        assertEquals(entries[0], projection.firstEntryAtRow(index = 0, columns = 3))
        assertEquals(entries[3], projection.firstEntryAtRow(index = 1, columns = 3))
    }

    @Test
    fun invalidRowsAndColumnCountsHaveNoFirstEntry() {
        val projection = projection(listOf(entry("only")))

        assertNull(projection.firstEntryAtRow(index = -1, columns = 3))
        assertNull(projection.firstEntryAtRow(index = 1, columns = 3))
        assertNull(projection.firstEntryAtRow(index = 0, columns = 0))
    }

    private fun projection(entries: List<LibraryVerticalEntry>) = LibraryVerticalProjection(
        availableSections = emptyList(),
        selectedSectionKey = null,
        availableTypes = emptyList(),
        selectedType = null,
        entries = entries,
    )

    private fun entry(id: String) = LibraryVerticalEntry(
        item = LibraryItem(id = id, type = "movie", name = id, savedAtEpochMs = 0L),
        section = LibrarySection(type = "movie", displayTitle = "Movies", items = emptyList()),
    )
}

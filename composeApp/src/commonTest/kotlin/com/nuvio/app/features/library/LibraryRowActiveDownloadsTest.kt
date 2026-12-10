package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryRowActiveDownloadsTest {
    @Test
    fun noResolverMeansNoPerRowDownloadList() {
        val entries = listOf(entry("one"), entry("two"), entry("three"))
        var calls = 0

        val result = resolveRowActiveDownloads(entries) {
            calls++
            null
        }

        assertEquals(3, result?.size)
        assertEquals(3, calls)
    }

    @Test
    fun absentResolverDoesNotCreateAnAllNullList() {
        val entries = listOf(entry("one"), entry("two"), entry("three"))
        assertNull(resolveRowActiveDownloads(entries, activeDownloadItemFor = null))
    }

    private fun entry(id: String) = LibraryVerticalEntry(
        item = LibraryItem(id = id, type = "movie", name = id, savedAtEpochMs = 0L),
        section = LibrarySection(type = "movie", displayTitle = "Movies", items = emptyList()),
    )
}

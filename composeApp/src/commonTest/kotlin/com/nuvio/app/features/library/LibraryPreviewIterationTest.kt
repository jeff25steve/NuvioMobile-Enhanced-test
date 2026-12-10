package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryPreviewIterationTest {
    @Test
    fun previewIterationReadsOnlyTheRequestedPrefix() {
        var reads = 0
        val items = object : AbstractList<LibraryItem>() {
            override val size: Int = 100
            override fun get(index: Int): LibraryItem {
                reads++
                return LibraryItem(
                    id = "item-$index",
                    type = "movie",
                    name = "Item $index",
                    savedAtEpochMs = index.toLong(),
                )
            }
        }
        val visited = mutableListOf<String>()

        forEachLibraryPreviewItem(items, previewLimit = 3) { index, item ->
            assertEquals(visited.size, index)
            visited += item.id
        }

        assertEquals(listOf("item-0", "item-1", "item-2"), visited)
        assertEquals(3, reads)
    }

    @Test
    fun previewIterationRejectsNegativeLimitsLikeTake() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            forEachLibraryPreviewItem(emptyList(), previewLimit = -1) { _, _ -> }
        }
    }
}

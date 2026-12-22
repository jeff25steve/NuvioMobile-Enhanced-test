package com.nuvio.app.features.streams

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class ProgressiveStreamOrderTest {
    @Test
    fun eachPublicationMatchesStableFullSort() {
        val random = Random(53)
        val names = listOf(null, "", "Alpha", "alpha", "  ", "Zebra", "É", "İ", "日本語")
        var merged = emptyList<StreamItem>()
        var expected = emptyList<StreamItem>()
        repeat(60) { batch ->
            val source = names.random(random)
            val incoming = List(random.nextInt(12)) { index ->
                StreamItem(
                    name = names.random(random),
                    description = names.random(random),
                    sourceName = if (batch % 9 == 0) names.random(random) else source,
                    addonName = "Provider",
                    addonId = "plugin:one",
                    url = "https://example.com/$batch/$index",
                )
            }
            expected = (expected + incoming).sortedWith(compareBy(
                { it.sourceName.orEmpty().lowercase() },
                { it.streamLabel.lowercase() },
                { it.streamSubtitle.orEmpty().lowercase() },
            ))
            val previous = merged
            merged = previous.mergeScraperStreams(incoming)
            if (incoming.isEmpty()) assertSame(previous, merged)
            assertEquals(expected, merged)
        }
    }

    @Test
    fun insertingNewSourceOnlyCopiesExistingRowsOnce() {
        val rows = List(1024) { StreamItem(addonName = "A", addonId = "plugin:a", sourceName = "A") }
        var reads = 0
        val counted = object : AbstractList<StreamItem>() {
            override val size get() = rows.size
            override fun get(index: Int): StreamItem = rows[index].also { reads++ }
        }
        val added = rows.first().copy(sourceName = "B")
        val merged = counted.mergeScraperStreams(listOf(added))
        assertSame(added, merged.last())
        // One copy into the immutable publication plus a logarithmic insertion search.
        kotlin.test.assertTrue(reads <= rows.size + 12, "Read $reads items")
    }
}

package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamSourceGroupingTest {
    @Test
    fun `source grouping preserves stream order and falls back to addon name`() {
        val streams = listOf(
            StreamItem(name = "zeta-stream", sourceName = "zeta", addonName = "Addon", addonId = "addon"),
            StreamItem(name = "alpha-stream", sourceName = "Alpha", addonName = "Addon", addonId = "addon"),
            StreamItem(name = "fallback-first", sourceName = null, addonName = "Fallback", addonId = "addon"),
            StreamItem(name = "fallback-second", sourceName = " ", addonName = "Fallback", addonId = "addon"),
        )

        val grouped = groupStreamItemsBySource(streams)

        assertEquals(listOf("Alpha", "Fallback", "zeta"), grouped.sortedSourceNames)
        assertEquals(
            listOf("fallback-first", "fallback-second"),
            grouped.streamsBySource["Fallback"]?.map(StreamItem::name),
        )
        assertEquals(listOf("zeta-stream"), grouped.streamsBySource["zeta"]?.map(StreamItem::name))
    }
}

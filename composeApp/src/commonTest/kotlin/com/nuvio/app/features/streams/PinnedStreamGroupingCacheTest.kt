package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class PinnedStreamGroupingCacheTest {
    @Test
    fun providerArrivalAndReorderingDoNotReadPreviouslyGroupedRows() {
        var reads = 0
        val row = StreamItem(addonId = "plugin", addonName = "Provider", sourceName = "A")
        val rows = object : AbstractList<StreamItem>() {
            override val size = 40
            override fun get(index: Int): StreamItem {
                reads++
                return row
            }
        }
        val original = AddonStreamGroup("Provider", "plugin", rows)
        val arriving = AddonStreamGroup("Second", "plugin", listOf(
            StreamItem(addonId = "plugin", addonName = "Second", sourceName = "B"),
        ))
        val cache = PinnedStreamGroupingCache()
        val pins = listOf("plugin|A")
        val first = cache.get(listOf(original), pins, false)
        val before = reads
        val updated = cache.get(listOf(arriving, original), pins, false)
        assertEquals(before, reads)
        assertSame(first.pinnedGroups.single(), updated.pinnedGroups.single())
        assertEquals(1, updated.remainingGroups.size)
    }

    @Test
    fun replacingOneGroupKeepsTheOtherSourceBucketsAndNeverReusesOldRows() {
        val a = StreamItem(addonId = "a", addonName = "A", sourceName = "One")
        val b = StreamItem(addonId = "b", addonName = "B", sourceName = "Two")
        val groupA = AddonStreamGroup("A", "a", listOf(a))
        val groupB = AddonStreamGroup("B", "b", listOf(b))
        val cache = PinnedStreamGroupingCache()
        val initial = cache.get(listOf(groupA, groupB), emptyList(), false)
        val changed = groupB.copy(streams = listOf(b.copy(sourceName = "Three")))
        val next = cache.get(listOf(changed, groupA), emptyList(), false)
        assertSame(initial.remainingGroups[0], next.remainingGroups[1])
        assertSame(groupA.streams, next.remainingGroups[1].sources.streamsBySource["One"])
        assertEquals(listOf("Three"), next.remainingGroups[0].sources.sortedSourceNames)
        assertEquals(listOf("Two"), initial.remainingGroups[1].sources.sortedSourceNames)
    }

    @Test
    fun downloadsAndDirectResolversKeepPriorityAndAreNeverLiftedBySourcePin() {
        val item = StreamItem(addonId = "addon:A", addonName = "A", sourceName = "X")
        val direct = item.copy(clientResolve = StreamClientResolve(type = "debrid", service = "test", isCached = true))
        val group = AddonStreamGroup("A", "addon:A", listOf(item, direct, item))
        val local = AddonStreamGroup("Local", DOWNLOADED_ADDON_ID, listOf(item))
        val cache = PinnedStreamGroupingCache()
        val split = cache.get(listOf(group, local), listOf("addon:A|X"), false)
        assertSame(local, split.pinnedGroups.first().group)
        assertEquals(listOf(item, item), split.pinnedGroups.last().group.streams)
        assertEquals(listOf(direct), split.remainingGroups.single().group.streams)
    }

    @Test
    fun `same immutable snapshot and pinned ids reuse the grouping result`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val cache = PinnedStreamGroupingCache()

        val first = cache.get(groups, emptyList(), hasSmartStreams = false)
        val second = cache.get(groups, emptyList(), hasSmartStreams = false)

        assertSame(first, second)
    }

    @Test
    fun `new groups snapshot invalidates grouping even when contents are equal`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val replacement = groups.map { it.copy() }
        val cache = PinnedStreamGroupingCache()

        val first = cache.get(groups, emptyList(), hasSmartStreams = false)
        val second = cache.get(replacement, emptyList(), hasSmartStreams = false)

        assertNotSame(groups, replacement)
        assertNotSame(first, second)
        assertEquals(first, second)
    }

    @Test
    fun `pinned ids changes invalidate the cached split`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val cache = PinnedStreamGroupingCache()

        val first = cache.get(groups, emptyList(), hasSmartStreams = false)
        val second = cache.get(groups, listOf("provider"), hasSmartStreams = false)

        assertNotSame(first, second)
    }

    @Test
    fun `smart stream mode bypasses pinned grouping and restores it when disabled`() {
        val groups = listOf(AddonStreamGroup("Provider", "provider", emptyList()))
        val cache = PinnedStreamGroupingCache()

        val normal = cache.get(groups, emptyList(), hasSmartStreams = false)
        val smart = cache.get(groups, emptyList(), hasSmartStreams = true)
        val restored = cache.get(groups, emptyList(), hasSmartStreams = false)

        assertEquals(1, normal.remainingGroups.size)
        assertEquals(emptyList(), smart.pinnedGroups)
        assertEquals(emptyList(), smart.remainingGroups)
        assertNotSame(normal, restored)
        assertEquals(normal, restored)
    }
}

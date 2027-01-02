package com.nuvio.app.features.streams

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class SmartPickerTest {
    private val device = SmartDeviceProfile(
        SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
        onWifi = true,
        memoryMb = 8192,
    )

    private fun row(id: String, name: String = "1080p") =
        StreamItem(name = name, addonName = "Provider", addonId = "provider", url = "https://example.test/$id")

    @Test
    fun progressivePickerReadsOnlyNewProviderRows() {
        val cache = SmartPickerCache()
        var reads = 0
        val groups = MutableList(24) { AddonStreamGroup("Source", "provider:$it", emptyList(), isLoading = true) }
        for (step in groups.indices) {
            val rows = List(80) { row("$step/$it") }
            val counted = object : AbstractList<StreamItem>() {
                override val size = rows.size
                override fun get(index: Int) = rows[index].also { reads++ }
            }
            groups[step] = groups[step].copy(streams = counted, isLoading = false)
            val state = StreamsUiState(groups = groups.toList(), isAnyLoading = step != groups.lastIndex)
            val result = SmartStreamRanking.compute(state, state, SmartStreamSettings(), device, true, false, cache = cache)
            assertEquals((step + 1) * 80, result.shownCount)
            assertSame(rows.last(), result.sortedStreams?.last())
        }
        assertEquals(24 * 80, reads)
        // The last update may reuse prior rows but must release them.
        assertEquals(0, cache.groups.size)
    }

    @Test
    fun changesToScoringInputsInvalidateRowsAndOversizedListsAreReleased() {
        val cache = SmartPickerCache()
        val rows = listOf(row("hd"), row("cam", "CAM"))
        val group = AddonStreamGroup("Provider", "provider", rows)
        val state = StreamsUiState(groups = listOf(group), isAnyLoading = true)
        val defaults = SmartStreamSettings()
        val unfiltered = defaults.copy(filters = SmartStreamFilters(hideLowQuality = false))
        fun compute(settings: SmartStreamSettings, enabled: Boolean, duration: Int) =
            SmartStreamRanking.compute(state, state, settings, device, enabled, false, duration, cache)

        assertEquals(1, compute(defaults, true, 120).shownCount)
        assertEquals(2, compute(unfiltered, true, 120).shownCount)
        val previous = cache.groups.getValue("provider")
        compute(unfiltered, true, 120)
        assertSame(previous, cache.groups.getValue("provider"))
        compute(unfiltered, false, 120)
        val disabled = cache.groups.getValue("provider")
        assertNotSame(previous, disabled)
        compute(unfiltered, false, 45)
        assertNotSame(disabled, cache.groups.getValue("provider"))
        val large = state.copy(groups = listOf(group.copy(streams = List(3_001) { rows.first() })))
        val result = SmartStreamRanking.compute(large, large, defaults, device, true, false, cache = cache)
        assertEquals(3_001, result.shownCount)
        assertEquals(0, cache.groups.size)
    }

    @Test
    fun incrementalResultsMatchFreshRankingAcrossTiesReplacementsAndSearch() {
        val random = Random(819)
        val rows = List(12) { i ->
            List(9) { j -> row("$i/$j", listOf("CAM", "1080p", "720p", "4K").random(random)) }
        }
        // Duplicate provider ids and identical scores must not change provider order.
        val groups = rows.mapIndexed { i, streams -> AddonStreamGroup("Group $i", "p${i % 10}", streams) }
        val cache = SmartPickerCache()
        for (sort in SmartSortMode.entries) {
            val settings = SmartStreamSettings(sortMode = sort)
            var current = groups
            repeat(24) { step ->
                if (step % 3 == 0) current = current.shuffled(random)
                if (step % 4 == 0) current = current.toMutableList().apply {
                    val i = random.nextInt(size)
                    this[i] = this[i].copy(streams = this[i].streams.reversed(), isLoading = false)
                }
                val all = StreamsUiState(
                    groups = current, selectedFilter = if (step % 6 == 0) "p0" else null,
                    isAnyLoading = step != 23,
                )
                val list = if (step % 7 == 0) all.copy(groups = current.takeLast(1)) else all
                val expected = SmartStreamRanking.compute(list, all, settings, device, true, false)
                val result = SmartStreamRanking.compute(list, all, settings, device, true, false, cache = cache)
                assertEquals(expected, result, "$sort, step $step")
            }
        }
    }
}

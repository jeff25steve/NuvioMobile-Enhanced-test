package com.nuvio.bench

import com.nuvio.app.features.streams.*

/** One screen, one completed immutable provider group per update. */
internal class PickerJourney {
    private val device = SmartDeviceProfile(
        SmartScreenInfo(1920, 1080, emptySet(), true, false, false, externalDisplay = false, isTablet = false),
        onWifi = true,
        memoryMb = 8192,
    )
    private val settings = SmartStreamSettings()
    private val releases = listOf("1080p.WEB-DL.AVC", "2160p.BluRay.AV1", "720p.HDTV", "CAM", "1080p.HEVC.ENG")
    private val states = run {
        val groups = MutableList(12) { AddonStreamGroup("Provider$it", "p$it", emptyList(), isLoading = true) }
        groups.indices.map { i ->
            val rows = List(40) { j ->
                StreamItem(
                    name = "Release.$i.$j." + releases[(i + j) % releases.size],
                    addonName = "Provider$i", addonId = "p$i", url = "https://example.test/$i/$j",
                    behaviorHints = StreamBehaviorHints(videoSize = (j + 1) * 100_000_000L),
                )
            }
            groups[i] = groups[i].copy(streams = rows, isLoading = false)
            StreamsUiState(groups = groups.toList(), isAnyLoading = i != groups.lastIndex)
        }
    }
    private val rebuilt = states.map { state ->
        state.copy(groups = state.groups.map { it.copy(streams = it.streams.toList()) })
    }
    private val ready = listOf(states.last())

    fun run(name: String, verify: MutableList<String>? = null): Int {
        val picker = Picker()
        var check = 1
        val inputs = when (name) {
            "rebuilt" -> rebuilt
            "ready" -> ready
            else -> states
        }
        for (state in inputs) {
            val result = picker.compute(state, settings, device)
            check = 31 * check + (result.best?.stream?.url?.hashCode() ?: 0)
            check = 31 * check + result.shownCount
            check = 31 * check + result.totalCount
            verify?.add(result.toString())
            for (row in result.sortedStreams.orEmpty()) check = check * 31 + (row.url?.hashCode() ?: 0)
        }
        return check
    }
}

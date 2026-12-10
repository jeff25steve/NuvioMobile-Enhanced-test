package com.nuvio.app.features.streams

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PinnedStreamSourcesRepository {
    private const val SEPARATOR = "\n"

    private val _pinnedSourceIds = MutableStateFlow<List<String>>(emptyList())
    val pinnedSourceIds: StateFlow<List<String>> = _pinnedSourceIds.asStateFlow()

    private var hasLoaded = false

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun clearLocalState() {
        hasLoaded = false
        _pinnedSourceIds.value = emptyList()
    }

    fun sourceKeyFor(addonId: String, sourceName: String?): String {
        val source = sourceName?.trim()?.takeIf { it.isNotEmpty() }
        return if (source == null) addonId else "$addonId|$source"
    }

    fun sourceKeyFor(stream: StreamItem): String =
        sourceKeyFor(addonId = stream.addonId, sourceName = stream.sourceName)

    fun isPinned(sourceKey: String): Boolean = sourceKey in _pinnedSourceIds.value

    fun setPinned(sourceKey: String, pinned: Boolean) {
        val normalized = sourceKey.trim()
        if (normalized.isEmpty()) return
        ensureLoaded()
        val current = _pinnedSourceIds.value
        val updated = when {
            pinned && normalized in current -> return
            pinned -> current + normalized
            else -> current.filterNot { it == normalized }
        }
        if (updated == current) return
        persist(updated)
        _pinnedSourceIds.value = updated
    }

    fun toggle(sourceKey: String) {
        // Load persisted pins before reading the current value. Otherwise the first toggle
        // after process start sees the empty placeholder and cannot unpin an existing source.
        ensureLoaded()
        val current = _pinnedSourceIds.value
        val updated = togglePinnedSourceIds(current, sourceKey)
        if (updated == current) return
        persist(updated)
        _pinnedSourceIds.value = updated
    }

    private fun loadFromDisk() {
        hasLoaded = true
        _pinnedSourceIds.value = StreamBadgeSettingsStorage.loadPinnedStreamSources()
            ?.split(SEPARATOR)
            ?.map(String::trim)
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()
    }

    private fun persist(ids: List<String>) {
        StreamBadgeSettingsStorage.savePinnedStreamSources(ids.joinToString(SEPARATOR))
    }
}


/** Pure read-modify-write step used after persisted pin state has been initialized. */
internal fun togglePinnedSourceIds(current: List<String>, sourceKey: String): List<String> {
    val normalized = sourceKey.trim()
    if (normalized.isEmpty()) return current
    return if (normalized in current) current.filterNot { it == normalized } else current + normalized
}

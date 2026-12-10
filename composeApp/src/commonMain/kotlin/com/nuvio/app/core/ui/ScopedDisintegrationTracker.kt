package com.nuvio.app.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal data class DisintegrationTrackedItem<K, T>(
    val key: K,
    val item: T,
    val exiting: Boolean,
)

internal class ScopedDisintegrationTracker<S, K, T>(
    private val itemKey: (T) -> K,
) {
    private val exiting = LinkedHashMap<K, Pair<T, Int>>()
    private val armedRequests = LinkedHashMap<K, Long>()
    private var previous = LinkedHashMap<K, Pair<T, Int>>()
    private var activeScope: S? = null
    private var hasActiveScope = false
    private var lastRequest: DisintegrationRequest<K>? = null
    private var invalidations by mutableStateOf(0)
    private var cachedEntries: List<DisintegrationTrackedItem<K, T>>? = null
    private var cachedItems: List<T>? = null
    private var cachedScope: S? = null
    private var cachedRequest: DisintegrationRequest<K>? = null
    private var cachedInvalidations: Int = 0

    fun onDisintegrated(key: K) {
        if (exiting.remove(key) != null) invalidations++
    }

    fun reset() {
        exiting.clear()
        armedRequests.clear()
        previous = LinkedHashMap()
        activeScope = null
        hasActiveScope = false
        clearCachedEntries()
    }

    private fun clearCachedEntries() {
        cachedEntries = null
        cachedItems = null
        cachedScope = null
        cachedRequest = null
        cachedInvalidations = 0
    }

    /**
     * Reuses the last immutable display projection only when its input snapshot is still
     * identical. Checking keys, positions and item identities also catches callers that
     * mutate a backing List in place instead of publishing a replacement list.
     */
    private fun cachedEntriesFor(
        scope: S,
        items: List<T>,
        request: DisintegrationRequest<K>?,
        invalidationVersion: Int,
    ): List<DisintegrationTrackedItem<K, T>>? {
        val entries = cachedEntries ?: return null
        if (
            cachedItems !== items ||
            cachedScope != scope ||
            cachedRequest != request ||
            cachedInvalidations != invalidationVersion ||
            previous.size != items.size
        ) {
            return null
        }

        for (index in items.indices) {
            val item = items[index]
            val key = itemKey(item)
            val previousItem = previous[key] ?: return null
            if (previousItem.second != index || previousItem.first !== item) return null
        }

        return entries
    }

    fun sync(
        scope: S,
        items: List<T>,
        request: DisintegrationRequest<K>? = null,
    ): List<DisintegrationTrackedItem<K, T>> {
        val invalidationVersion = invalidations

        if (!hasActiveScope || activeScope != scope) {
            exiting.clear()
            armedRequests.clear()
            previous = LinkedHashMap()
            clearCachedEntries()
            activeScope = scope
            hasActiveScope = true
        }

        if (request != null && request != lastRequest) {
            if (request.isActive) {
                if (request.key in previous) {
                    armedRequests[request.key] = request.id
                }
            } else if (armedRequests[request.key] == request.id) {
                armedRequests.remove(request.key)
            }
            lastRequest = request
        }

        cachedEntriesFor(
            scope = scope,
            items = items,
            request = request,
            invalidationVersion = invalidationVersion,
        )?.let { return it }

        val current = LinkedHashMap<K, Pair<T, Int>>()
        items.forEachIndexed { index, item -> current[itemKey(item)] = item to index }

        for ((key, info) in previous) {
            if (key !in current && key !in exiting && armedRequests.remove(key) != null) {
                exiting[key] = info
            }
        }
        for (key in current.keys) {
            exiting.remove(key)
        }
        previous = current

        val entries = ArrayList<DisintegrationTrackedItem<K, T>>(items.size + exiting.size)
        items.forEach { item ->
            val key = itemKey(item)
            entries += DisintegrationTrackedItem(key, item, exiting = false)
        }
        exiting.entries
            .sortedBy { it.value.second }
            .forEach { (key, info) ->
                val insertAt = info.second.coerceIn(0, entries.size)
                entries.add(insertAt, DisintegrationTrackedItem(key, info.first, exiting = true))
            }

        cachedEntries = entries
        cachedItems = items
        cachedScope = scope
        cachedRequest = request
        cachedInvalidations = invalidationVersion
        return entries
    }
}

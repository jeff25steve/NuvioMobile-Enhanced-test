package com.nuvio.app.features.addons

/** Returns a reordered copy, or null when the requested move cannot change the list. */
internal fun <T> moveListItem(
    items: List<T>,
    fromIndex: Int,
    toIndex: Int,
): List<T>? {
    if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) {
        return null
    }
    return items.toMutableList().apply {
        add(toIndex, removeAt(fromIndex))
    }
}

package com.nuvio.app.features.details

/**
 * Appends only unseen keys while preserving the original and incoming order.
 * Avoids materializing an ID list, filtered page and concatenated list for every page.
 * If the page contributes nothing, the existing list instance is retained.
 */
internal fun <T> appendUniqueByKey(
    existing: List<T>,
    incoming: List<T>,
    keyOf: (T) -> String,
): List<T> {
    if (incoming.isEmpty()) return existing

    val seenKeys = HashSet<String>(existing.size + incoming.size)
    existing.forEach { item -> seenKeys += keyOf(item) }

    var merged: ArrayList<T>? = null
    for (item in incoming) {
        if (seenKeys.add(keyOf(item))) {
            val destination = merged ?: ArrayList<T>(existing.size + incoming.size).also { list ->
                list.addAll(existing)
                merged = list
            }
            destination += item
        }
    }

    return merged ?: existing
}

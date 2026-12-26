package com.nuvio.app.core.ui

internal data class DuplicateSafeLazyEntry<T>(
    val value: T,
    val lazyKey: Any,
)

internal class DuplicateSafeLazyKeysCache<T>(
    private val key: (T) -> Any,
) {
    private var source: List<T>? = null
    private var entries: List<DuplicateSafeLazyEntry<T>> = emptyList()

    fun getOrCreate(items: List<T>): List<DuplicateSafeLazyEntry<T>> {
        if (source === items) return entries

        return items.withDuplicateSafeLazyKeys(key).also { derived ->
            source = items
            entries = derived
        }
    }
}

internal fun <T> List<T>.withDuplicateSafeLazyKeys(key: (T) -> Any): List<DuplicateSafeLazyEntry<T>> {
    val keyCounts = groupingBy(key).eachCount()
    // Reserve every real key before assigning synthetic keys, including keys
    // whose text already resembles an occurrence suffix.
    val nextOccurrence = mutableMapOf<String, Int>()

    return map { entry ->
        val baseKey = key(entry)
        val lazyKey = if (keyCounts[baseKey] == 1) {
            baseKey
        } else {
            val prefix = "$baseKey#"
            var occurrence = nextOccurrence.getOrElse(prefix) { 0 }
            var candidate = "$prefix$occurrence"
            while (keyCounts.containsKey(candidate)) {
                occurrence++
                candidate = "$prefix$occurrence"
            }
            nextOccurrence[prefix] = occurrence + 1
            candidate
        }
        DuplicateSafeLazyEntry(value = entry, lazyKey = lazyKey)
    }
}

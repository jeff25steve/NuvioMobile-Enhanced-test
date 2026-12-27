package com.nuvio.app.features.details

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Access-ordered cache bounded by both entry count and caller-defined weight.
 *
 * The weight is computed before taking the lock. The critical section only
 * mutates the linked map and running weight, and never suspends or performs I/O.
 * A single oversized newly inserted entry is retained rather than evicting the entire cache.
 */
internal class MetaCacheLru<V : Any>(
    private val maxEntries: Int,
    private val maxWeight: Int = Int.MAX_VALUE,
    private val weigh: (V) -> Int = { 1 },
) {
    private data class Entry<V>(val value: V, val weight: Int)

    private val lock = SynchronizedObject()
    private val entries = LinkedHashMap<String, Entry<V>>()
    private var totalWeight = 0L
    private var generation = 0L

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxWeight > 0) { "maxWeight must be positive" }
    }

    val size: Int
        get() = synchronized(lock) { entries.size }

    operator fun get(key: String): V? = synchronized(lock) {
        val entry = entries.remove(key) ?: return@synchronized null
        entries[key] = entry
        entry.value
    }

    operator fun set(key: String, value: V) {
        put(key, value, expectedGeneration = null)
    }

    private fun put(key: String, value: V, expectedGeneration: Long?): Boolean {
        val entry = Entry(value, weigh(value).coerceAtLeast(0))
        return synchronized(lock) {
            if (expectedGeneration != null && expectedGeneration != generation) {
                return@synchronized false
            }
            entries.remove(key)?.let { totalWeight -= it.weight }
            entries[key] = entry
            totalWeight += entry.weight.toLong()

            while (
                entries.size > 1 &&
                (entries.size > maxEntries || totalWeight > maxWeight.toLong())
            ) {
                val eldestKey = entries.keys.firstOrNull() ?: break
                entries.remove(eldestKey)?.let { totalWeight -= it.weight }
            }
            true
        }
    }

    /** Captures the current cache lifetime before a background request suspends. */
    fun captureWriter(): (String, V) -> Boolean {
        val expectedGeneration = synchronized(lock) { generation }
        return { key, value -> put(key, value, expectedGeneration) }
    }

    fun clear() {
        synchronized(lock) {
            generation += 1
            entries.clear()
            totalWeight = 0L
        }
    }

    fun retainOnly(key: String?) {
        synchronized(lock) {
            generation += 1
            val kept = key?.let(entries::get)
            entries.clear()
            totalWeight = 0L
            if (key != null && kept != null) {
                entries[key] = kept
                totalWeight = kept.weight.toLong()
            }
        }
    }
}

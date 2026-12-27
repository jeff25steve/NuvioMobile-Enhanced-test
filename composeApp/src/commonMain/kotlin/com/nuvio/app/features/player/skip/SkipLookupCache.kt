package com.nuvio.app.features.player.skip

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Empty provider results may mean a timeout, not a missing episode. Keep them long enough
 * to avoid repeated lookups on immediate re-entry, but let later playback try again.
 */
internal class SkipLookupCache<T>(
    private val capacity: Int,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private class Entry<T>(val values: List<T>, val retryAt: TimeMark?)

    private val lock = SynchronizedObject()
    private val entries = LinkedHashMap<String, Entry<T>>()

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    operator fun get(key: String): List<T>? = synchronized(lock) {
        val entry = entries.remove(key) ?: return@synchronized null
        if (entry.retryAt?.hasPassedNow() == true) return@synchronized null
        entries[key] = entry
        entry.values
    }

    operator fun set(key: String, values: List<T>) {
        synchronized(lock) {
            // A second overlapping lookup may finish empty after a successful one.
            if (values.isEmpty() && entries[key]?.values?.isNotEmpty() == true) return@synchronized
            entries.remove(key)
            val retryAt = if (values.isEmpty()) timeSource.markNow() + 60.seconds else null
            entries[key] = Entry(values, retryAt)
            if (entries.size > capacity) entries.remove(entries.keys.first())
        }
    }
}

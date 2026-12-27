package com.nuvio.app.features.home

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * One refresh has a fixed set of cache keys. Share their index across publications
 * and detach just the section references on the first write after a snapshot.
 * Settings can take a snapshot between any two results, even during throttling.
 */
internal class HomeSectionBuffer(
    requestedKeys: Collection<String> = emptyList(),
    previous: Snapshot? = null,
) {
    private val lock = SynchronizedObject()
    private val slots = buildMap<String, Int>(requestedKeys.size) {
        for (key in requestedKeys) {
            if (key !in this) this[key] = size
        }
    }
    val cacheKeys: Set<String> get() = slots.keys

    private var rows = arrayOfNulls<HomeCatalogSection>(slots.size).apply {
        if (previous != null) {
            for ((key, index) in slots) this[index] = previous[key]
        }
    }
    private var shared: Snapshot? = null

    fun record(key: String, section: HomeCatalogSection) {
        val slot = slots.getValue(key)
        synchronized(lock) {
            if (shared != null) {
                rows = rows.copyOf()
                shared = null
            }
            rows[slot] = section
        }
    }

    fun snapshot(): Snapshot = synchronized(lock) {
        shared ?: Snapshot(slots, rows).also { shared = it }
    }

    class Snapshot internal constructor(
        private val slots: Map<String, Int>,
        private val rows: Array<HomeCatalogSection?>,
    ) {
        operator fun get(key: String): HomeCatalogSection? = slots[key]?.let { rows[it] }

        fun isNotEmpty(): Boolean = rows.any { it != null }
    }

    companion object {
        fun restore(entries: List<Pair<String, HomeCatalogSection>>): HomeSectionBuffer {
            val buffer = HomeSectionBuffer(entries.map { it.first })
            for ((key, section) in entries) buffer.record(key, section)
            return buffer
        }
    }
}

/**
 * A disk restore, a refresh (even with identical keys), and a profile clear
 * each install a distinct buffer. Only the current owner can commit a result.
 * Build projections and read storage outside the lock.
 */
internal class HomeSectionStore {
    private val lock = SynchronizedObject()
    private var owner = HomeSectionBuffer()
    val current: HomeSectionBuffer get() = synchronized(lock) { owner }

    fun replace(next: HomeSectionBuffer) {
        synchronized(lock) { owner = next }
    }

    fun beginRefresh(
        keys: Collection<String>,
        shouldStart: () -> Boolean,
    ): HomeSectionBuffer? = synchronized(lock) {
        if (!shouldStart()) return@synchronized null
        HomeSectionBuffer(keys, owner.snapshot()).also { owner = it }
    }

    fun commit(
        expected: HomeSectionBuffer,
        next: HomeSectionBuffer = expected,
        publish: () -> Unit,
    ): Boolean = synchronized(lock) {
        if (owner !== expected) return@synchronized false
        owner = next
        publish()
        true
    }
}

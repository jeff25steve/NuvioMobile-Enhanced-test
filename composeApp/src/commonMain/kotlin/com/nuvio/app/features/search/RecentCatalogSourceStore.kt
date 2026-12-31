package com.nuvio.app.features.search

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Retired refreshes cannot republish after a source/profile change. */
internal class RecentCatalogSourceStore {
    private val lock = SynchronizedObject()
    private var token = Any()
    private val source = MutableStateFlow<RecentCatalogSearchInput?>(null)

    val changes: Flow<Unit> = source.map { Unit }

    fun begin(): Any = synchronized(lock) {
        token = Any()
        source.value = null
        token
    }

    fun isCurrent(expected: Any): Boolean = synchronized(lock) { token === expected }

    fun publish(expected: Any, input: RecentCatalogSearchInput): Boolean {
        // Never acquire metadata/provider owner locks inside this slot.
        if (!input.isCurrent()) return false
        return synchronized(lock) {
            if (token !== expected) return@synchronized false
            source.value = input
            true
        }
    }

    fun capture(): RecentCatalogSearchInput? {
        val input = source.value ?: return null
        if (input.isCurrent() && source.value === input) return input
        synchronized(lock) {
            if (source.value === input) {
                token = Any()
                source.value = null
            }
        }
        return null
    }
}

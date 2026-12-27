package com.nuvio.app.features.player

import java.lang.ref.WeakReference

/**
 * Main-thread-only weak identity slots. The Activity and its effect-owned
 * token may disappear independently; the process singleton owns neither.
 */
internal class PictureInPictureActivitySlots<A : Any, V : Any> {
    private class Entry<A : Any, V : Any>(activity: A, value: V) {
        val activity = WeakReference(activity)
        val value = WeakReference(value)
    }

    private val entries = mutableListOf<Entry<A, V>>()

    private fun prune() {
        entries.removeAll { it.activity.get() == null || it.value.get() == null }
    }

    fun current(activity: A): V? {
        prune()
        return entries.firstOrNull { it.activity.get() === activity }?.value?.get()
    }

    fun replace(activity: A, value: V): V? {
        val previous = current(activity)
        entries.removeAll { it.activity.get() === activity }
        entries += Entry(activity, value)
        return previous
    }

    fun remove(activity: A, expected: V): Boolean {
        if (current(activity) !== expected) return false
        entries.removeAll { it.activity.get() === activity && it.value.get() === expected }
        return true
    }
}

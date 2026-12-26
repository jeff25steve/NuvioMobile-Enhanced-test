package com.nuvio.app.features.home

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Owns just the collection fallback, including its visible state and active lookup lifetime. */
internal class HomeCollectionHeroFallback<T>(private val scope: CoroutineScope) {
    internal data class Snapshot<T>(
        val key: String? = null,
        val items: List<T> = emptyList(),
        val resolving: Boolean = false,
    )

    private val lock = SynchronizedObject()
    private val state = MutableStateFlow(Snapshot<T>())
    val snapshot: Snapshot<T> get() = state.value
    private var attempt: Any? = null
    private var job: Job? = null

    /** Invalidate before cancelling; an obsolete completion must never publish another hero. */
    fun clear(onChanged: () -> Unit = {}) {
        val previous = synchronized(lock) {
            val changed = state.value.key != null
            val old = job
            attempt = null
            job = null
            state.value = Snapshot()
            if (changed) onChanged()
            old
        }
        previous?.cancel()
    }

    fun refresh(
        key: String,
        refreshSources: Boolean,
        load: suspend () -> List<T>,
        onChanged: () -> Unit,
    ) {
        val jobs = synchronized(lock) {
            if (!refreshSources && state.value.key == key) return
            val previous = job
            val owner = Any()
            attempt = owner
            state.value = Snapshot(key = key, resolving = true)
            val next = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val items = load()
                    currentCoroutineContext().ensureActive()
                    synchronized(lock) {
                        if (attempt === owner) {
                            attempt = null
                            job = null
                            state.value = Snapshot(key = key, items = items)
                            onChanged()
                        }
                    }
                } finally {
                    synchronized(lock) {
                        if (attempt === owner) {
                            // A failed/cancelled current lookup must not leave the fallback
                            // permanently resolving or prevent a later same-key retry.
                            attempt = null
                            job = null
                            state.value = Snapshot()
                            onChanged()
                        }
                    }
                }
            }
            job = next
            onChanged()
            previous to next
        }
        jobs.first?.cancel()
        jobs.second.start()
    }
}

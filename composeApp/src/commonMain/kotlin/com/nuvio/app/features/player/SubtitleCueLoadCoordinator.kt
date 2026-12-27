package com.nuvio.app.features.player

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Owns the manual cue-list request on the player UI scope. The small state lock
 * protects attempt identity only; provider work, UI publication and cancellation
 * happen outside it.
 */
internal class SubtitleCueLoadCoordinator {
    private class Attempt(val token: Any, val identity: Any, val job: Job)

    private val lock = SynchronizedObject()
    private var active: Attempt? = null
    private var publishedIdentity: Any? = null

    fun hasActive(identity: Any): Boolean = synchronized(lock) { active?.identity == identity }

    fun hasResult(identity: Any): Boolean = synchronized(lock) { publishedIdentity == identity }

    fun invalidate() {
        val previous = synchronized(lock) {
            val old = active
            active = null
            publishedIdentity = null
            old
        }
        previous?.job?.cancel()
    }

    private fun owns(token: Any): Boolean = synchronized(lock) { active?.token === token }

    fun <T> start(
        scope: CoroutineScope,
        identity: Any,
        isCurrent: () -> Boolean,
        onLoading: () -> Unit,
        load: suspend () -> T,
        onResult: (T) -> Unit,
        onCancelled: () -> Unit,
    ): Job {
        val token = Any()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = load()
                currentCoroutineContext().ensureActive()
                // All UI handlers and this scope run on the player UI thread.
                if (owns(token) && isCurrent()) {
                    synchronized(lock) {
                        if (active?.token === token) publishedIdentity = identity
                    }
                    if (owns(token)) onResult(result)
                }
            } catch (cancellation: CancellationException) {
                if (owns(token) && isCurrent()) onCancelled()
                throw cancellation
            } finally {
                synchronized(lock) {
                    if (active?.token === token) active = null
                }
            }
        }
        val previous = synchronized(lock) {
            val old = active
            if (publishedIdentity != identity) publishedIdentity = null
            active = Attempt(token, identity, job)
            old
        }
        previous?.job?.cancel()
        onLoading()
        if (!job.start() && owns(token)) {
            synchronized(lock) { if (active?.token === token) active = null }
            if (isCurrent()) onCancelled()
        }
        return job
    }
}

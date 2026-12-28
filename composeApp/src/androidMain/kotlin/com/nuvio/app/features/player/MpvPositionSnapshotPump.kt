package com.nuvio.app.features.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * At most one native position observation is in flight and one more is pending.
 * Each read samples the current player state, so older queued position signals do
 * not represent distinct historical snapshots. Critical playback events stay direct.
 */
internal class MpvPositionSnapshotPump(
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    onSnapshotRequested: suspend () -> Unit,
) {
    private sealed interface Publication {
        data object None : Publication
        class Completed(val atMs: Long) : Publication
        data object Closed : Publication
    }

    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val publication = MutableStateFlow<Publication>(Publication.None)
    @Volatile
    private var reading = false

    private val worker = scope.launch(dispatcher) {
        for (signal in signals) {
            reading = true
            try {
                onSnapshotRequested()
                // Freshness starts when the read and its publication finish, not when
                // the observer (possibly on a native callback thread) enqueues a signal.
                val observed = publication.value
                if (observed !== Publication.Closed) {
                    publication.compareAndSet(observed, Publication.Completed(nowMs()))
                }
            } finally {
                reading = false
            }
        }
    }.also { job ->
        job.invokeOnCompletion {
            signals.cancel()
            publication.value = Publication.Closed
        }
    }

    /** MPV observer callbacks may arrive on a native callback thread; sending never blocks it. */
    fun request() {
        signals.trySend(Unit)
    }

    /**
     * Preserve the periodic fallback when native position events are absent, while sharing
     * the same worker while they are present. Recheck the latest completion after every
     * wait, so a slow read doesn't halve the original fallback cadence.
     */
    suspend fun runPeriodicFallback(intervalMs: Long) {
        require(intervalMs > 0L)
        while (true) {
            val observed = publication.value
            if (observed === Publication.Closed) return
            if (observed is Publication.Completed) {
                val elapsed = (nowMs() - observed.atMs).coerceAtLeast(0L)
                if (elapsed < intervalMs) {
                    delay(intervalMs - elapsed)
                    continue
                }
            }

            // Join any observation already in flight; otherwise queue one through
            // the conflated channel. The completion state also wakes us when closed.
            if (!reading) request()
            publication.first { it !== observed }
        }
    }

    fun close() {
        // A native read can take time to return after cancellation. Wake the fallback
        // immediately, and never let a late completion revive the closed owner.
        publication.value = Publication.Closed
        signals.cancel()
        worker.cancel()
    }
}

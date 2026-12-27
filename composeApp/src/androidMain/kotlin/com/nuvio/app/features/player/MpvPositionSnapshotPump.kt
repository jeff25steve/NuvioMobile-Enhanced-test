package com.nuvio.app.features.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * At most one native position observation is in flight and one more is pending.
 * Each read samples the current player state, so older queued position signals do
 * not represent distinct historical snapshots. Critical playback events stay direct.
 */
internal class MpvPositionSnapshotPump(
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    onSnapshotRequested: suspend () -> Unit,
) {
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val worker = scope.launch(dispatcher) {
        for (signal in signals) onSnapshotRequested()
    }.also { job ->
        job.invokeOnCompletion { signals.cancel() }
    }

    /** MPV observer callbacks may arrive on a native callback thread; sending never blocks it. */
    fun request() {
        signals.trySend(Unit)
    }

    fun close() {
        signals.cancel()
        worker.cancel()
    }
}

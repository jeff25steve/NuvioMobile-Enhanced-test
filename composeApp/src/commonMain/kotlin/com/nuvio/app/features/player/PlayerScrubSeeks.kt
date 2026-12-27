package com.nuvio.app.features.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Main-thread only. The final seek bypasses this queue and cancels any pending drag. */
internal class PlayerScrubSeeks(
    private val scope: CoroutineScope,
    private val awaitFrame: suspend () -> Unit,
    private val seek: (Long) -> Unit,
) {
    private var latestMs = 0L
    private var pending: Job? = null

    fun offer(positionMs: Long) {
        latestMs = positionMs
        if (pending?.isActive == true) return
        pending = scope.launch {
            awaitFrame()
            pending = null
            seek(latestMs)
        }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
    }
}

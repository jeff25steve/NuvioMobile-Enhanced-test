package com.nuvio.app.features.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration

/** Stream in completion order without creating a suspended job for every deferred title. */
internal fun <T, R> CoroutineScope.homeNextUpResults(
    candidates: List<T>,
    maxConcurrent: Int,
    resolve: suspend (T) -> R,
): ReceiveChannel<R> {
    require(maxConcurrent > 0)
    return channelFlow {
        val pending = candidates.iterator()
        val lock = Mutex()
        repeat(minOf(maxConcurrent, candidates.size)) {
            launch {
                try {
                    while (true) {
                        ensureActive()
                        val candidate = lock.withLock {
                            if (!pending.hasNext()) return@launch
                            pending.next()
                        }
                        send(resolve(candidate))
                    }
                } catch (cancelled: CancellationException) {
                    // The consumer expects one result per candidate. A cancelled
                    // worker must cancel the stream instead of silently exiting.
                    this@channelFlow.cancel(cancelled)
                    throw cancelled
                }
            }
        }
    }.buffer(maxConcurrent).produceIn(this)
}

/** Select atomically so a publish timeout cannot consume and then discard a result. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun <T : Any> ReceiveChannel<T>.receiveNextUpBeforePublish(remaining: Duration): T? =
    tryReceive().getOrNull() ?: select {
        onReceive { it }
        onTimeout(remaining) { null }
    }

/** Used serially by the initial and deferred batches of one resolution. */
internal class HomeNextUpPublisher(private val publish: suspend () -> Boolean) {
    private var needsSave = true

    suspend fun publishChanges() {
        needsSave = !publish()
    }

    suspend fun finishBatch() {
        // Publish the fallback even when all requests failed, or retry a failed save.
        if (needsSave) publishChanges()
    }
}

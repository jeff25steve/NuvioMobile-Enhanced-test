package com.nuvio.app.features.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Record every provider result on the collecting coroutine. Publish the first result and
 * priority changes immediately, otherwise flush dirty rows even if the next provider stalls.
 * The repository publishes the final non-loading state itself when the channel closes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun <T> Flow<T>.collectHomeCatalogUpdates(
    interval: Duration,
    clock: TimeSource = TimeSource.Monotonic,
    record: (T) -> Boolean,
    publish: () -> Unit,
) = coroutineScope {
    val results = produceIn(this)
    var lastPublish: TimeMark? = null
    var pending = false
    while (true) {
        val last = lastPublish
        // Select atomically: a timeout around receive() could discard a concurrent result.
        val next = if (pending && last != null) {
            select<ChannelResult<T>?> {
                results.onReceiveCatching { it }
                onTimeout(interval - last.elapsedNow()) { null }
            }
        } else {
            results.receiveCatching()
        }
        ensureActive()
        if (next != null) {
            if (next.isClosed) {
                next.exceptionOrNull()?.let { throw it }
                break
            }
            val urgent = record(next.getOrThrow())
            if (!urgent && last != null && last.elapsedNow() < interval) {
                pending = true
                continue
            }
        }
        lastPublish = clock.markNow()
        pending = false
        publish()
    }
}

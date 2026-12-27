package com.nuvio.app.features.player

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One running artwork request and at most one latest pending request. */
internal class LatestArtworkWork {
    private val worker = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1),
        { task -> Thread(task, "NuvioNowPlayingArtwork").apply { isDaemon = true } },
    )
    private var latest: Work? = null

    @Synchronized
    fun replace(cancel: () -> Unit, run: () -> Unit) {
        clear()
        val work = Work(cancel, run)
        latest = work
        worker.execute(work)
    }

    @Synchronized
    fun clear() {
        latest?.let { previous ->
            latest = null
            previous.cancel()
            worker.remove(previous)
        }
    }

    @Synchronized
    fun close() {
        clear()
        worker.shutdownNow()
    }

    private class Work(
        private val cancelRequest: () -> Unit,
        private val runRequest: () -> Unit,
    ) : Runnable {
        private val cancelled = AtomicBoolean()

        fun cancel() {
            if (cancelled.compareAndSet(false, true)) cancelRequest()
        }

        override fun run() {
            if (!cancelled.get()) runRequest()
        }
    }
}

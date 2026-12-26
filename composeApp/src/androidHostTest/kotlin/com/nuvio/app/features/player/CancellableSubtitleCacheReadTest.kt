package com.nuvio.app.features.player

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class CancellableSubtitleCacheReadTest {
    @Test
    fun cancellingCallerCancelsBlockingReadInsteadOfWaitingForItsTimeout() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val work = async {
            cancellableSubtitleCacheRead(
                cancelRead = {
                    cancelled.set(true)
                    release.countDown()
                },
                read = {
                    started.complete(Unit)
                    check(release.await(10, TimeUnit.SECONDS)) { "Read was never cancelled" }
                    throw IOException("Disconnected")
                },
            )
        }
        try {
            withTimeout(3_000) { started.await() }
            withTimeout(3_000) { work.cancelAndJoin() }
            assertTrue(cancelled.get())
        } finally {
            // Keep the baseline reproduction bounded even when the cancellation hook is absent.
            release.countDown()
            work.cancelAndJoin()
        }
    }

    @Test
    fun successfulBlockingReadReturnsItsValue() = runBlocking {
        val cancelled = AtomicBoolean(false)
        assertEquals(42, cancellableSubtitleCacheRead(cancelRead = { cancelled.set(true) }) { 42 })
        assertFalse(cancelled.get())
    }

    @Test
    fun ordinaryReadFailureStillReachesCaller() = runBlocking {
        val failure = IOException("Disconnected")
        val cancelled = AtomicBoolean(false)
        val thrown = assertFailsWith<IOException> {
            cancellableSubtitleCacheRead(cancelRead = { cancelled.set(true) }) { throw failure }
        }
        // Coroutine stack-trace recovery may return an IOException copy with the
        // original as its cause when JVM assertions/debugging are enabled.
        assertEquals(failure.message, thrown.message)
        assertTrue(generateSequence<Throwable>(thrown) { it.cause }.take(8).any { it === failure })
        assertFalse(cancelled.get())
    }
}

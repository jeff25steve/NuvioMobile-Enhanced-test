package com.nuvio.app.features.autosync

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class AutoSyncNativeTrackMutationTest {
    @Test
    fun cancellationWhileWaitingForNativeMonitorPreventsTrackMutation(): Unit = runBlocking {
        val monitor = Any()
        val entered = CountDownLatch(1)
        val mutated = AtomicBoolean(false)
        val observedFailure = AtomicReference<Throwable?>()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val worker = synchronized(monitor) {
                val job = launch(dispatcher) {
                    entered.countDown()
                    try {
                        mutateLibassTrackIfActive(monitor, currentCoroutineContext()) {
                            mutated.set(true)
                        }
                    } catch (cancel: CancellationException) {
                        observedFailure.set(cancel)
                        throw cancel
                    }
                }
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                job.cancel()
                job
            }
            worker.join()
            assertTrue(worker.isCancelled)
            assertFalse(mutated.get())
            assertIs<CancellationException>(observedFailure.get())
        }
    }

    @Test
    fun activeMutationRemainsUnderExistingHandlerMonitor(): Unit = runBlocking {
        val monitor = Any()
        var calls = 0
        mutateLibassTrackIfActive(monitor, currentCoroutineContext()) {
            assertTrue(Thread.holdsLock(monitor))
            calls++
        }
        assertEquals(1, calls)
    }

    @Test
    fun nativeMutationFailureIsNotSwallowed(): Unit = runBlocking {
        val error = assertFailsWith<IllegalStateException> {
            mutateLibassTrackIfActive(Any(), currentCoroutineContext()) {
                error("native track failed")
            }
        }
        assertEquals("native track failed", error.message)
    }
}

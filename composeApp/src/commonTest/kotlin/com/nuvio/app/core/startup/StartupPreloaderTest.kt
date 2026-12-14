package com.nuvio.app.core.startup

import com.nuvio.app.features.profiles.isProfileCacheLoadGenerationCurrent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext

class StartupPreloaderTest {
    @Test
    fun `app gate loads cached profiles when platform startup preload did not run`() {
        assertTrue(shouldLoadProfileCacheFromAppGate(startupPreloadCompleted = false))
    }

    @Test
    fun `app gate does not repeat cached profile loading after startup preload`() {
        assertFalse(shouldLoadProfileCacheFromAppGate(startupPreloadCompleted = true))
    }
    @Test
    fun `profile cache load is accepted while its generation remains current`() {
        assertTrue(isProfileCacheLoadGenerationCurrent(expectedGeneration = 4L, currentGeneration = 4L))
    }

    @Test
    fun `profile cache load is rejected after in memory state is cleared`() {
        assertFalse(isProfileCacheLoadGenerationCurrent(expectedGeneration = 4L, currentGeneration = 5L))
    }

    @Test
    fun `downloads transfer store and repository load stay on the supplied IO dispatcher`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val order = mutableListOf<String>()
        val contexts = mutableListOf<CoroutineContext>()

        val warmup = async {
            runDownloadsWarmup(
                dispatcher = dispatcher,
                preloadTransferStore = {
                    order += "transferStore"
                    contexts += currentCoroutineContext()
                },
                ensureRepositoryLoaded = {
                    order += "repository"
                    contexts += currentCoroutineContext()
                },
            )
        }

        runCurrent()
        warmup.await()

        assertEquals(listOf("transferStore", "repository"), order)
        assertTrue(contexts.all { it[ContinuationInterceptor] === dispatcher })
    }

    @Test
    fun `independent startup reads overlap the ordered critical reads`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val started = mutableSetOf<String>()
        val gate = CompletableDeferred<Unit>()
        val sequentialStarted = CompletableDeferred<Unit>()

        val preload = async {
            runStartupPreloadWork(
                dispatcher = dispatcher,
                sequential = {
                    sequentialStarted.complete(Unit)
                    gate.await()
                },
                independent = listOf(
                    {
                        started += "continueWatching"
                        gate.await()
                    },
                    {
                        started += "homeSnapshot"
                        gate.await()
                    },
                ),
            )
        }

        runCurrent()

        assertEquals(setOf("continueWatching", "homeSnapshot"), started)
        assertTrue(sequentialStarted.isCompleted)

        gate.complete(Unit)
        preload.await()
    }

    @Test
    fun `post frame warmup trace labels identify every independent operation`() {
        assertEquals(
            listOf(
                "downloadsTransferStore",
                "downloadsRepository",
                "liveTv",
                "playerSettings",
                "p2pSettings",
                "servers",
                "metaScreen",
                "library",
            ),
            POST_FRAME_WARMUP_TRACE_LABELS,
        )
    }

    @Test
    fun `post frame async trace labels stay within Android trace label limit`() {
        assertTrue(POST_FRAME_WARMUP_TRACE_LABELS.all { "Nuvio.Warmup.$it".length <= 127 })
    }

    @Test
    fun `async trace cookie remains paired across dispatcher switch`() = runTest {
        var startedName: String? = null
        var startedCookie: Int? = null
        var endedName: String? = null
        var endedCookie: Int? = null
        var operationDispatcher: CoroutineContext? = null
        val beginDispatcher = currentCoroutineContext()[ContinuationInterceptor]

        val result = tracePostFrameWarmup(
            name = "dispatcherSwitch",
            beginTrace = { name ->
                startedName = name
                41.also { startedCookie = it }
            },
            endTrace = { name, cookie ->
                endedName = name
                endedCookie = cookie
            },
        ) {
            withContext(Dispatchers.IO) {
                operationDispatcher = currentCoroutineContext()
                "warmup-result"
            }
        }

        assertEquals("warmup-result", result)
        assertTrue(operationDispatcher?.get(ContinuationInterceptor) !== beginDispatcher)
        assertEquals("Nuvio.Warmup.dispatcherSwitch", startedName)
        assertEquals(startedName, endedName)
        assertEquals(41, startedCookie)
        assertEquals(startedCookie, endedCookie)
    }

    @Test
    fun `async trace begin failure does not block warmup work`() = runTest {
        var operationRan = false
        var endCalls = 0

        val result = tracePostFrameWarmup(
            name = "test",
            beginTrace = { throw IllegalStateException("trace unavailable") },
            endTrace = { _, _ -> endCalls++ },
        ) {
            operationRan = true
            "warmup-result"
        }

        assertTrue(operationRan)
        assertEquals(0, endCalls)
        assertEquals("warmup-result", result)
    }

    @Test
    fun `async trace end failure does not replace warmup result`() = runTest {
        val result = tracePostFrameWarmup(
            name = "test",
            beginTrace = { 7 },
            endTrace = { _, _ -> throw IllegalStateException("trace close failed") },
        ) {
            "warmup-result"
        }

        assertEquals("warmup-result", result)
    }

    @Test
    fun `async trace is ended with its original cookie when warmup is cancelled`() = runTest {
        var startedCookie: Int? = null
        var endedCookie: Int? = null
        val warmup = async {
            tracePostFrameWarmup(
                name = "cancelled",
                beginTrace = { 73.also { startedCookie = it } },
                endTrace = { _, cookie -> endedCookie = cookie },
            ) {
                awaitCancellation()
            }
        }

        // Start the child and run beginTrace before cancellation; otherwise runTest may
        // cancel the undispatched async body before it records the cookie.
        runCurrent()
        assertEquals(73, startedCookie)

        warmup.cancelAndJoin()

        assertEquals(73, startedCookie)
        assertEquals(startedCookie, endedCookie)
    }

    @Test
    fun `async trace end failure does not replace original warmup exception`() = runTest {
        val original = IllegalArgumentException("warmup failed")
        val thrown = assertFailsWith<IllegalArgumentException> {
            tracePostFrameWarmup(
                name = "test",
                beginTrace = { 9 },
                endTrace = { _, _ -> throw IllegalStateException("trace close failed") },
            ) {
                throw original
            }
        }

        assertSame(original, thrown)
    }
}

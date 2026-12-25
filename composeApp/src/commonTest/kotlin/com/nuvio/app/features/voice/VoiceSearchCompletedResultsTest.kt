package com.nuvio.app.features.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSearchCompletedResultsTest {
    @Test
    fun slowProviderDoesNotDiscardCompletedMatches() = runTest {
        val streamed = mutableListOf<String>()
        val start = currentTime
        var slowCancelled = false
        val requests: List<suspend () -> List<String>> = listOf(
            { delay(100); listOf("first") },
            { try { delay(10_000); listOf("slow") } finally { slowCancelled = true } },
            { delay(500); listOf("second") },
        )
        val result = collectCompletedVoiceSearchResults(requests, 8_000) { streamed += it }

        assertEquals(listOf("first", "second"), streamed)
        assertEquals(listOf("first", "second"), result)
        assertEquals(8_000L, currentTime - start)
        assertTrue(slowCancelled)
    }

    @Test
    fun completedMatchSurvivesDeadlineWhileProgressCallbackIsSuspended() = runTest {
        val requests: List<suspend () -> List<String>> = listOf({ listOf("match") })
        val result = collectCompletedVoiceSearchResults(requests, 100) {
            delay(1_000)
        }
        assertEquals(listOf("match"), result)
    }

    @Test
    fun finalSourceOrderAndProgressiveCompletionOrderArePreserved() = runTest {
        val streamed = mutableListOf<String>()
        val requests: List<suspend () -> List<String>> = listOf(
            { delay(500); listOf("first") },
            { delay(50); listOf("second") },
            { emptyList() },
        )
        val result = collectCompletedVoiceSearchResults(requests, 8_000) { streamed += it }
        assertEquals(listOf("second", "first"), streamed)
        assertEquals(listOf("first", "second"), result)
    }

    @Test
    fun callerCancellationStillPropagates() = runTest {
        val requests: List<suspend () -> List<String>> = listOf({ delay(1_000); listOf("late") })
        assertFailsWith<TimeoutCancellationException> {
            withTimeout(50) {
                collectCompletedVoiceSearchResults(requests, 8_000) { error("Cancelled request published results") }
            }
        }
    }
    @Test
    fun slowAddonsDoNotConsumeAllWorkerSlotsBeforeServersCanSearch() = runTest {
        val permits = Semaphore(4)
        val started = mutableListOf<String>()
        val published = mutableListOf<String>()
        val addonRequests: List<suspend () -> List<String>> = List(8) { index ->
            {
                permits.withPermit {
                    started += "addon-$index"
                    delay(10_000)
                    listOf("addon-$index")
                }
            }
        }
        val serverRequests: List<suspend () -> List<String>> = List(2) { index ->
            {
                permits.withPermit {
                    started += "server-$index"
                    delay(100)
                    listOf("server-$index")
                }
            }
        }
        val result = collectConnectedVoiceSearchSourceFamilies(addonRequests, serverRequests, 8_000) {
            published += it
        }
        assertEquals(listOf("addon-0", "server-0", "addon-1", "server-1"), started.take(4))
        assertEquals(listOf("server-0", "server-1"), published)
        assertEquals(listOf("server-0", "server-1"), result)
        assertEquals(8_000L, currentTime)
    }

    @Test
    fun slowServersDoNotPreventAddonMatchesAndSingleFamilyRetainsOrder() = runTest {
        val permits = Semaphore(4)
        val addons: List<suspend () -> List<String>> = List(2) { index ->
            { permits.withPermit { delay(100); listOf("addon-$index") } }
        }
        val servers: List<suspend () -> List<String>> = List(8) { index ->
            { permits.withPermit { delay(10_000); listOf("server-$index") } }
        }
        assertEquals(listOf("addon-0", "addon-1"), collectConnectedVoiceSearchSourceFamilies(addons, servers, 8_000) {})
        assertEquals(listOf("addon-0", "addon-1"), collectConnectedVoiceSearchSourceFamilies(addons, emptyList(), 8_000) {})
        assertEquals(listOf("addon-0", "addon-1"), collectConnectedVoiceSearchSourceFamilies(emptyList(), addons, 8_000) {})
    }

    @Test
    fun bothSourceFamiliesAcquirePermitsOnDefaultDispatcherAndCallerCancellationReleasesThem() = runBlocking {
        val permits = Semaphore(4)
        val entered = List(2) { CompletableDeferred<Unit>() }
        val addons: List<suspend () -> List<String>> = List(8) {
            { permits.withPermit { awaitCancellation() } }
        }
        val servers: List<suspend () -> List<String>> = entered.map { signal ->
            {
                permits.withPermit {
                    signal.complete(Unit)
                    awaitCancellation()
                }
            }
        }
        val search = launch(Dispatchers.Default) {
            collectConnectedVoiceSearchSourceFamilies(addons, servers, 8_000) {}
        }
        try {
            withTimeout(5_000) { entered.forEach { it.await() } }
        } finally {
            search.cancelAndJoin()
        }
        assertEquals(4, permits.availablePermits)
    }

}

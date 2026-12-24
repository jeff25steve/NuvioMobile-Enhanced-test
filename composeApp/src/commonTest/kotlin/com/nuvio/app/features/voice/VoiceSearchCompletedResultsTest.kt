package com.nuvio.app.features.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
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
}

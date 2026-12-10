package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayerSourceFallbackWaitTest {
    @Test
    fun waitsForSourceUpdatesAndKeepsTheCandidateFromThatEmission() = runBlocking {
        val state = MutableStateFlow(StreamsUiState(isAnyLoading = true))
        val candidate = StreamItem(
            name = "Fallback",
            url = "https://example.com/fallback.mkv",
            addonName = "Test",
            addonId = "test",
        )
        var evaluations = 0
        val result = CompletableDeferred<SourceFallbackWaitResult>()

        val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
            result.complete(
                requireNotNull(
                    awaitSourceFallbackCandidate(state, timeoutMs = 5_000L) { current ->
                        evaluations++
                        candidate.takeUnless { current.isAnyLoading }
                    },
                ),
            )
        }

        // The current loading state is inspected once; collection then suspends for the next update.
        assertEquals(false, waiter.isCompleted)
        state.value = StreamsUiState(isAnyLoading = false)
        waiter.join()

        val waitResult = result.await()
        assertEquals(candidate, waitResult.candidate)
        assertEquals(2, evaluations)
        assertTrue(waitResult.waitedMs >= 0L)
    }
}

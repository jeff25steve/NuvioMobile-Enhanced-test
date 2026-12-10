package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals

class PlayerSourceFallbackWaitTest {
    @Test
    fun waitsForSourceStateChangesInsteadOfPolling() = runBlocking {
        val state = MutableStateFlow(StreamsUiState(isAnyLoading = true))
        val result = CompletableDeferred<StreamsUiState>()

        val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
            result.complete(awaitSourceFallbackState(state, timeoutMs = 5_000L) { !it.isAnyLoading }!!)
        }

        // Undispatched start ensures the collector has observed the loading state and suspended.
        assertEquals(false, waiter.isCompleted)
        state.value = StreamsUiState(isAnyLoading = false)
        waiter.join()

        assertEquals(false, result.await().isAnyLoading)
    }
}

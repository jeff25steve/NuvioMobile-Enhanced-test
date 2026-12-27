package com.nuvio.app.features.player

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class IndependentEpisodeStreamsTest {
    private fun group(id: String) = AddonStreamGroup(
        addonName = "fixture",
        addonId = "fixture",
        streams = listOf(StreamItem(name = id, addonName = "fixture", addonId = "fixture")),
    )

    @Test
    fun concurrentLookupsKeepTheirOwnEpisodeResults() = runTest {
        val firstStarted = CompletableDeferred<MutableStateFlow<StreamsUiState>>()
        val secondStarted = CompletableDeferred<MutableStateFlow<StreamsUiState>>()
        val first = async {
            awaitIndependentEpisodeStreams(1000) { _, state ->
                state.value = StreamsUiState(requestToken = "first", isAnyLoading = true)
                firstStarted.complete(state)
            }
        }
        val stateA = firstStarted.await()
        val second = async {
            awaitIndependentEpisodeStreams(1000) { _, state ->
                state.value = StreamsUiState(requestToken = "second", isAnyLoading = true)
                secondStarted.complete(state)
            }
        }
        val stateB = secondStarted.await()
        stateB.value = StreamsUiState(requestToken = "second", groups = listOf(group("episode two")))
        stateA.value = StreamsUiState(requestToken = "first", groups = listOf(group("episode one")))
        assertEquals(listOf("episode one"), first.await().map { it.name })
        assertEquals(listOf("episode two"), second.await().map { it.name })
        assertNotSame(stateA, stateB)
    }

    @Test
    fun timeoutReturnsOnlyArrivedRowsAndStopsOwnedCollector() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val rows = awaitIndependentEpisodeStreams(50) { owner, state ->
            state.value = StreamsUiState(groups = listOf(group("partial")), isAnyLoading = true)
            owner.launch {
                try {
                    delay(1000)
                    state.value = StreamsUiState(groups = listOf(group("late")))
                } finally {
                    cancelled.complete(Unit)
                }
            }
        }
        assertEquals(listOf("partial"), rows.map { it.name })
        assertTrue(cancelled.isCompleted)
    }

    @Test
    fun callerCancellationStopsOnlyItsOwnCollector() = runTest {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val otherStarted = CompletableDeferred<MutableStateFlow<StreamsUiState>>()
        val other = async {
            awaitIndependentEpisodeStreams(1000) { _, state ->
                state.value = StreamsUiState(isAnyLoading = true)
                otherStarted.complete(state)
            }
        }
        val otherState = otherStarted.await()
        val caller = launch {
            awaitIndependentEpisodeStreams(1000) { owner, state ->
                state.value = StreamsUiState(isAnyLoading = true)
                owner.launch {
                    try {
                        started.complete(Unit)
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }
            }
        }
        started.await()
        caller.cancelAndJoin()
        assertTrue(cancelled.isCompleted)
        otherState.value = StreamsUiState(groups = listOf(group("other")))
        assertEquals(listOf("other"), other.await().map { it.name })
    }
}

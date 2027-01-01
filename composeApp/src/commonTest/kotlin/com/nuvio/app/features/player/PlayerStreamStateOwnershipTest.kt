package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamsEmptyStateReason
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerStreamStateOwnershipTest {
    @Test
    fun lateCompletionFromPriorEpisodeCannotEndNewSearch() {
        val fresh = StreamsUiState(requestToken = "player:2", isAnyLoading = true)
        val state = MutableStateFlow(fresh)
        state.updateForPlayerStreamRequest("player:1") {
            it.copy(isAnyLoading = false, emptyStateReason = StreamsEmptyStateReason.NoStreamsFound)
        }
        assertEquals(fresh, state.value)
    }

    @Test
    fun cancelledPreparationCannotModifyRetainedCacheOrClearedState() {
        val retained = StreamsUiState(requestToken = null, selectedFilter = "addon")
        val state = MutableStateFlow(retained)
        state.updateForPlayerStreamRequest("player:1") {
            it.copy(selectedFilter = "obsolete", isAnyLoading = true)
        }
        assertEquals(retained, state.value)
        state.value = StreamsUiState()
        state.updateForPlayerStreamRequest("player:1") {
            it.copy(isAnyLoading = true)
        }
        assertEquals(StreamsUiState(), state.value)
    }

    @Test
    fun replacementDuringCompareAndSetCannotCommitOldMutation() {
        val state = MutableStateFlow(StreamsUiState(requestToken = "player:1", isAnyLoading = true))
        val fresh = StreamsUiState(requestToken = "player:2", isAnyLoading = true)
        var calls = 0

        state.updateForPlayerStreamRequest("player:1") { current ->
            // Force a new attempt between the old update's read and compare-and-set.
            if (++calls == 1) state.value = fresh
            current.copy(isAnyLoading = false)
        }

        assertEquals(1, calls)
        assertEquals(fresh, state.value)
    }

    @Test
    fun currentRequestCanStillPublishProgressively() {
        val state = MutableStateFlow(StreamsUiState(requestToken = "player:2", isAnyLoading = true))
        state.updateForPlayerStreamRequest("player:2") { it.copy(selectedFilter = "addon") }
        state.updateForPlayerStreamRequest("player:2") { it.copy(isAnyLoading = false) }
        assertEquals(
            StreamsUiState(requestToken = "player:2", selectedFilter = "addon", isAnyLoading = false),
            state.value,
        )
    }
    @Test
    fun exactRequestTokenStillRejectsRevokedOwnerBeforeAndDuringMutation() {
        val original = StreamsUiState(requestToken = "player:2", isAnyLoading = true)
        val state = MutableStateFlow(original)
        var currentOwner = false
        state.updateForPlayerStreamRequest("player:2", { currentOwner }) {
            error("Revoked owner must not transform the visible state")
        }
        assertEquals(original, state.value)
        currentOwner = true
        state.updateForPlayerStreamRequest("player:2", { currentOwner }) {
            currentOwner = false
            it.copy(selectedFilter = "late")
        }
        assertEquals(original, state.value)
    }
}

package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A background lookup observes its own rows, never the active player's episode panel. */
internal suspend fun awaitIndependentEpisodeStreams(
    timeoutMs: Long,
    start: suspend (CoroutineScope, MutableStateFlow<StreamsUiState>) -> Unit,
): List<StreamItem> = coroutineScope {
    val state = MutableStateFlow(StreamsUiState())
    try {
        start(this, state)
        withTimeoutOrNull(timeoutMs) {
            state.first {
                it.emptyStateReason != null || (it.groups.isNotEmpty() && !it.isAnyLoading)
            }
        }
        // Keep the existing timeout behavior: return the rows already delivered.
        state.value.groups.flatMap { it.streams }
    } finally {
        // Only our collector/preparation children are cancelled. Shared provider sessions
        // retain their existing reuse and lifetime policies.
        coroutineContext.cancelChildren()
    }
}

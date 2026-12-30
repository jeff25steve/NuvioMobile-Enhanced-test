package com.nuvio.app.features.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.nuvio.app.core.ui.ScreenActivityEffect

/**
 * Zero means no pending request, not the next identity. Preserve a bounded
 * sequence across a tab's save/remount interval so clearing a request while
 * Search is absent cannot make its next retap alias the last consumed one.
 */
internal class SearchFocusRequests(private val sequence: MutableIntState) {
    var count by mutableIntStateOf(0)
        private set

    fun request() {
        // Zero remains reserved even at integer rollover. Consecutive
        // admitted requests always have different positive identities.
        sequence.intValue = if (sequence.intValue == Int.MAX_VALUE) 1 else sequence.intValue + 1
        count = sequence.intValue
    }

    fun clear() {
        count = 0
    }
}

@Composable
internal fun rememberSearchFocusRequests(vararg ownerKeys: Any?): SearchFocusRequests {
    val sequence = rememberSaveable { mutableIntStateOf(0) }
    // A changed owner drops the ephemeral pending request, but its next
    // request still receives a fresh identity relative to saved consumers.
    return remember(sequence, *ownerKeys) { SearchFocusRequests(sequence) }
}

@Composable
internal fun SearchFocusRequestEffect(requestCount: Int, onRequest: () -> Unit) {
    var handled by rememberSaveable { mutableIntStateOf(0) }
    val latestOnRequest by rememberUpdatedState(onRequest)
    ScreenActivityEffect(requestCount) { active ->
        if (requestCount == 0) {
            handled = 0
        } else if (active && requestCount > 0 && requestCount != handled) {
            // Consume before changing visibility/focus; route activation or
            // state restoration must never replay a completed retap.
            handled = requestCount
            latestOnRequest()
        }
    }
}

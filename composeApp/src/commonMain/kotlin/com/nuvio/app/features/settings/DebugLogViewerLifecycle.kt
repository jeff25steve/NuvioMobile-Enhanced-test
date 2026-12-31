package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.nuvio.app.core.logging.InAppLogEntry
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.flow.StateFlow

/** Do not subscribe to the process-local log stream while this viewer is inactive. */
@Composable
internal fun collectActiveDebugLogEntries(
    source: StateFlow<List<InAppLogEntry>>,
    active: Boolean,
): List<InAppLogEntry> = if (active) source.collectAsState().value else emptyList()

/** A rendered viewer's app-owned actions, including the exact transient keyword session. */
internal class DebugLogViewerActions(
    val memo: DebugLogViewerMemo,
    val keywordOpen: Boolean,
    private val readKeyword: () -> String,
    val keywordSession: Any,
    val isViewerCurrent: () -> Boolean,
    val keywordMatches: (String) -> Boolean,
    val changeKeywordOpen: (Boolean) -> Boolean,
    val changeKeyword: (String) -> Unit,
) {
    val keyword: String get() = readKeyword()
}

@Composable
internal fun rememberDebugLogViewerActions(screenActive: Boolean): DebugLogViewerActions {
    val currentScreenActive by rememberUpdatedState(screenActive)
    val memo = remember(screenActive) { DebugLogViewerMemo() }
    val lifetime = remember(memo) { atomic(true) }
    // A user may paste a private fragment: never save it across viewer lifetimes.
    var keywordOpen by remember(memo) { mutableStateOf(false) }
    var keyword by remember(memo) { mutableStateOf("") }
    var keywordSession by remember(memo) { mutableStateOf(Any()) }
    val renderedKeywordSession = keywordSession
    DisposableEffect(memo, lifetime) {
        onDispose {
            lifetime.value = false
            keyword = ""
            keywordOpen = false
            memo.clear()
        }
    }

    return remember(memo, renderedKeywordSession, keywordOpen) {
        fun currentViewer() = lifetime.value && currentScreenActive
        fun currentKeywordSession() = currentViewer() && keywordSession === renderedKeywordSession
        DebugLogViewerActions(
            memo = memo,
            keywordOpen = keywordOpen,
            readKeyword = { keyword },
            keywordSession = renderedKeywordSession,
            isViewerCurrent = ::currentViewer,
            keywordMatches = { expected -> currentKeywordSession() && keyword.trim() == expected },
            changeKeywordOpen = { open ->
                // Retire controls synchronously, including a queued close from
                // an earlier field after the user opened a replacement.
                if (currentKeywordSession() && keywordOpen != open) {
                    keywordSession = Any()
                    keywordOpen = open
                    if (!open) keyword = ""
                    true
                } else false
            },
            changeKeyword = {
                if (currentKeywordSession() && keywordOpen) keyword = it
            },
        )
    }
}

package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.nuvio.app.core.logging.InAppLogEntry
import kotlinx.coroutines.flow.StateFlow

/** Do not subscribe to the process-local log stream while this viewer is inactive. */
@Composable
internal fun collectActiveDebugLogEntries(
    source: StateFlow<List<InAppLogEntry>>,
    active: Boolean,
): List<InAppLogEntry> = if (active) source.collectAsState().value else emptyList()

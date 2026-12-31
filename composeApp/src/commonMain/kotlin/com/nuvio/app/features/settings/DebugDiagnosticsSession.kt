package com.nuvio.app.features.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.app.core.logging.InAppLogDiagnosticSummary

/** A short-lived, explicitly opened local projection. Never subscribes to log updates. */
internal class DebugDiagnosticsSession(
    private val readSnapshot: () -> InAppLogDiagnosticSummary,
) {
    var snapshot: InAppLogDiagnosticSummary? by mutableStateOf(null)
        private set

    fun open() {
        if (snapshot == null) snapshot = readSnapshot()
    }

    fun refresh() {
        if (snapshot != null) snapshot = readSnapshot()
    }

    fun close() {
        snapshot = null
    }
}

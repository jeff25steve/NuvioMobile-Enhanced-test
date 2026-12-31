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
    // Opaque identity of the rendered closed row or currently opened dialog.
    // Rotate synchronously before changing visibility so old queued actions
    // cannot open, refresh or dismiss a replacement session.
    var actionToken: Any by mutableStateOf(Any())
        private set
    private var retired = false

    fun open(expectedToken: Any) {
        if (!retired && actionToken === expectedToken && snapshot == null) {
            actionToken = Any()
            snapshot = readSnapshot()
        }
    }

    fun refresh(expectedToken: Any) {
        if (!retired && actionToken === expectedToken && snapshot != null) snapshot = readSnapshot()
    }

    fun close(expectedToken: Any) {
        if (!retired && actionToken === expectedToken && snapshot != null) {
            actionToken = Any()
            snapshot = null
        }
    }

    fun retire() {
        retired = true
        snapshot = null
    }
}

package com.nuvio.app.features.voice

/**
 * Main-thread-owned, one-shot admission for the API 34+ model download listener.
 * The system may keep downloading its model after the app's interaction expires.
 */
internal class AndroidVoiceSearchModelDownloadGate(
    private val scheduleTimeout: (Runnable, Long) -> Unit,
    private val removeTimeout: (Runnable) -> Unit,
) {
    internal class Attempt internal constructor(val target: Any, val sessionId: Long)
    private class Pending(val attempt: Attempt, val timeout: Runnable)
    private var pending: Pending? = null

    fun begin(target: Any, sessionId: Long, onTimeout: () -> Unit): Attempt {
        clear()
        val attempt = Attempt(target, sessionId)
        val timeout = Runnable {
            if (consume(attempt, target, sessionId)) onTimeout()
        }
        pending = Pending(attempt, timeout)
        scheduleTimeout(timeout, MODEL_DOWNLOAD_INTERACTION_TIMEOUT_MS)
        return attempt
    }

    fun consume(attempt: Attempt, target: Any, sessionId: Long): Boolean {
        val current = pending ?: return false
        if (current.attempt !== attempt || attempt.target !== target || attempt.sessionId != sessionId) return false
        pending = null
        removeTimeout(current.timeout)
        return true
    }

    fun clear() {
        val current = pending ?: return
        pending = null
        removeTimeout(current.timeout)
    }

    private companion object {
        const val MODEL_DOWNLOAD_INTERACTION_TIMEOUT_MS = 30_000L
    }
}

package com.nuvio.app.features.voice

internal expect object PlatformVoiceSearch {
    fun start(sessionId: Long, contextualPhrases: List<String> = emptyList())
    fun stop(sessionId: Long)
    fun setVoiceSurfaceVisible(sessionId: Long, visible: Boolean)
    fun showFeedback(message: String)
}

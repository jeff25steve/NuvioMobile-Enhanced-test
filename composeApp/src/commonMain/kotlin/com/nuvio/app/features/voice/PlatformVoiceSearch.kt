package com.nuvio.app.features.voice

internal expect object PlatformVoiceSearch {
    fun start(sessionId: Long)
    fun stop(sessionId: Long)
    fun setVoiceSurfaceVisible(sessionId: Long, visible: Boolean)
}

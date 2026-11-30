package com.nuvio.app.features.voice

import platform.Foundation.NSNotificationCenter

internal actual object PlatformVoiceSearch {
    actual fun start(sessionId: Long, contextualPhrases: List<String>) {
        NSNotificationCenter.defaultCenter.postNotificationName(
            "NuvioVoiceSearchStart",
            null,
            mapOf("sessionId" to sessionId, "contextualPhrases" to contextualPhrases),
        )
    }

    actual fun stop(sessionId: Long) {
        NSNotificationCenter.defaultCenter.postNotificationName(
            "NuvioVoiceSearchStop",
            null,
            mapOf("sessionId" to sessionId),
        )
    }

    actual fun setVoiceSurfaceVisible(sessionId: Long, visible: Boolean) {
        NSNotificationCenter.defaultCenter.postNotificationName(
            "NuvioVoiceSearchSurfaceVisibility",
            null,
            mapOf("sessionId" to sessionId, "visible" to visible),
        )
    }

    actual fun showFeedback(message: String) {
        NSNotificationCenter.defaultCenter.postNotificationName(
            "NuvioVoiceSearchFeedback",
            null,
            mapOf("message" to message),
        )
    }
}

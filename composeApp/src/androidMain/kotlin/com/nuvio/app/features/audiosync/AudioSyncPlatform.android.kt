package com.nuvio.app.features.audiosync

import com.nuvio.app.features.player.PlayerSettingsStorage

internal actual fun ensureAudioSyncInitialized() {
    val context = PlayerSettingsStorage.applicationContext() ?: return
    try {
        AudioSyncFallback.initialize(context)
    } catch (error: Exception) {
        android.util.Log.w(
            "AudioSync",
            "Optional AudioSync initialization failed; fallback remains unavailable",
            error,
        )
    }
}

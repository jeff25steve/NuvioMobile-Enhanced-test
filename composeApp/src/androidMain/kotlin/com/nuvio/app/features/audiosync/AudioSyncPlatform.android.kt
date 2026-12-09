package com.nuvio.app.features.audiosync

import com.nuvio.app.features.player.PlayerSettingsStorage

internal actual fun ensureAudioSyncInitialized() {
    PlayerSettingsStorage.applicationContext()?.let { context ->
        runCatching { AudioSyncFallback.initialize(context) }
            .onFailure {
                android.util.Log.w(
                    "AudioSync",
                    "Optional AudioSync initialization failed; fallback remains unavailable",
                    it,
                )
            }
    }
}

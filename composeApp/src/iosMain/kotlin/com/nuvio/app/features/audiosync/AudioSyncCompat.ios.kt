package com.nuvio.app.features.audiosync

// Android-only AudioSync: these actuals keep the shared source set linkable without
// starting background recognition or introducing an iOS implementation.
internal actual fun startAudioSyncThread(name: String, body: () -> Unit) = Unit

internal actual fun audioSyncIso3Language(value: String, code: String): String? =
    code.takeIf { it.length == 3 }

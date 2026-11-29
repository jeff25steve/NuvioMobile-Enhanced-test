package com.nuvio.app.features.voice

import platform.Foundation.NSNotificationCenter

internal actual object PlatformVoiceSearch {
    actual fun start() {
        NSNotificationCenter.defaultCenter.postNotificationName("NuvioVoiceSearchStart", null)
    }

    actual fun stop() {
        NSNotificationCenter.defaultCenter.postNotificationName("NuvioVoiceSearchStop", null)
    }
}

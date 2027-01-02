package com.nuvio.app.features.trakt

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object TraktConfig {
    actual val CLIENT_ID: String get() = RuntimeConfigBackend.getTraktConfig_CLIENT_ID()
    actual val REDIRECT_URI: String get() = RuntimeConfigBackend.getTraktConfig_REDIRECT_URI()
}

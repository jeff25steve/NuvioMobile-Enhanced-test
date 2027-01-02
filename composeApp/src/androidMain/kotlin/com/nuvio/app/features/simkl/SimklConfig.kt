package com.nuvio.app.features.simkl

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object SimklConfig {
    actual val CLIENT_ID: String get() = RuntimeConfigBackend.getSimklConfig_CLIENT_ID()
    actual val REDIRECT_URI: String get() = RuntimeConfigBackend.getSimklConfig_REDIRECT_URI()
    actual val APP_NAME: String get() = RuntimeConfigBackend.getSimklConfig_APP_NAME()
}

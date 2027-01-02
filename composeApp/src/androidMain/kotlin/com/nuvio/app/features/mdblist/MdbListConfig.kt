package com.nuvio.app.features.mdblist

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object MdbListConfig {
    actual val CLIENT_ID: String get() = RuntimeConfigBackend.getMdbListConfig_CLIENT_ID()
}

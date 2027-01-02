package com.nuvio.app.core.diagnostics

import com.nuvio.app.core.build.abi.RuntimeConfigBackend

actual object SentryConfig {
    actual val DSN: String get() = RuntimeConfigBackend.getSentryConfig_DSN()
}

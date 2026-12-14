package com.nuvio.app.core.startup

import android.os.Trace

internal actual fun beginPlatformTraceSection(name: String) {
    Trace.beginSection(name)
}

internal actual fun endPlatformTraceSection() {
    Trace.endSection()
}

package com.nuvio.app.core.startup

// Android Perfetto async trace events are intentionally unavailable on desktop.
internal actual fun beginPlatformAsyncTraceSection(name: String): Int? = null

internal actual fun endPlatformAsyncTraceSection(name: String, cookie: Int) = Unit

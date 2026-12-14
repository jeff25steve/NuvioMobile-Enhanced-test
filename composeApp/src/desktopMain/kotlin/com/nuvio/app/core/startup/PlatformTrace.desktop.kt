package com.nuvio.app.core.startup

// Android Perfetto sections are intentionally unavailable on desktop.
internal actual fun beginPlatformTraceSection(name: String) = Unit

internal actual fun endPlatformTraceSection() = Unit

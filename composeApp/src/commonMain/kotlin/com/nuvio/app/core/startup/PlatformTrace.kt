package com.nuvio.app.core.startup

/** Platform trace hooks used by shared startup coordination. */
internal expect fun beginPlatformTraceSection(name: String)

internal expect fun endPlatformTraceSection()

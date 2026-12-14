package com.nuvio.app.core.startup

/** Platform async trace hooks used by shared startup coordination. */
internal expect fun beginPlatformAsyncTraceSection(name: String): Int?

internal expect fun endPlatformAsyncTraceSection(name: String, cookie: Int)

package com.nuvio.app.core.startup

import android.os.Build
import android.os.Trace
import java.util.concurrent.atomic.AtomicInteger

private val nextWarmupTraceCookie = AtomicInteger(0)

internal actual fun beginPlatformAsyncTraceSection(name: String): Int? {
    // Async Trace APIs are available from API 29. Older devices keep the warmup unchanged.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val cookie = nextWarmupTraceCookie.incrementAndGet()
    Trace.beginAsyncSection(name, cookie)
    return cookie
}

internal actual fun endPlatformAsyncTraceSection(name: String, cookie: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Trace.endAsyncSection(name, cookie)
    }
}

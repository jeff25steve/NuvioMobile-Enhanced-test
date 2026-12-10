package com.nuvio.app.core.concurrency

/**
 * Resolves optional player artwork without converting caller cancellation into a missing logo.
 * Ordinary lookup failures remain a null fallback so artwork never blocks playback startup.
 */
internal suspend fun resolvePlayerLogoUrl(fetch: suspend () -> String?): String? =
    runCatchingUnlessCancelled { fetch() }
        .getOrNull()
        ?.takeIf(String::isNotBlank)

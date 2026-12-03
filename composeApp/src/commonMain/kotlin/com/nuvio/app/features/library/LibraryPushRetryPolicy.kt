package com.nuvio.app.features.library

private val libraryPushRetryDelaysMs = longArrayOf(
    10_000L, 30_000L, 90_000L, 5L * 60_000L, 15L * 60_000L, 30L * 60_000L,
)

/** One-based retry attempt; the final delay is reused to cap persistent failures. */
internal fun libraryPushRetryDelayMs(attempt: Int): Long {
    val index = (attempt - 1).coerceIn(0, libraryPushRetryDelaysMs.lastIndex)
    return libraryPushRetryDelaysMs[index]
}

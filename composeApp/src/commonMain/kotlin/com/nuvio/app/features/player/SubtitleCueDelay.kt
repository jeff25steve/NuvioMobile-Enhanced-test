package com.nuvio.app.features.player

/** Preserve the configured delay limits before narrowing or subtracting compensation. */
internal fun manualSubtitleCueDelayMs(capturedPositionMs: Long, cueStartMs: Long): Int? {
    if (capturedPositionMs < 0L || cueStartMs < 0L) return null
    val compensation = SUBTITLE_AUTO_SYNC_REACTION_COMPENSATION_MS
    // A difference of nonnegative Long positions is representable. Shifting the
    // clamp bounds avoids underflow from compensation and narrowing before clamp.
    val difference = capturedPositionMs - cueStartMs
    return (difference.coerceIn(
        SUBTITLE_DELAY_MIN_MS.toLong() + compensation,
        SUBTITLE_DELAY_MAX_MS.toLong() + compensation,
    ) - compensation).toInt()
}

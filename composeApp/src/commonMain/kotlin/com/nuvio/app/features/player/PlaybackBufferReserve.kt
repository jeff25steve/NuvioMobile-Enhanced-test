package com.nuvio.app.features.player

/**
 * Engine-reported media buffered ahead, plus estimated wall-clock reserve only
 * when playback runs at a different valid speed. This is not a prediction of
 * stalling: decoding, network delivery and player policy can still differ.
 */
internal data class PlaybackBufferReserve(
    val mediaAheadMs: Long,
    val wallAheadMs: Long? = null,
    val playbackSpeed: Float? = null,
)

/**
 * Existing VOD snapshot only; no sampling, network request, or seek. Never
 * present a stale/local estimate for an unrelated source, remote cast session
 * or opening/ended stream. Clamp the reported ahead position to media end.
 */
internal fun playbackBufferReserve(
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    sourceCurrent: Boolean,
    isLive: Boolean,
    isOpening: Boolean,
    isEnded: Boolean,
    isCasting: Boolean,
): PlaybackBufferReserve? {
    if (!sourceCurrent || isLive || isOpening || isEnded || isCasting ||
        durationMs <= 0L || positionMs !in 0L..durationMs || bufferedPositionMs < positionMs
    ) return null

    val ahead = bufferedPositionMs.coerceAtMost(durationMs) - positionMs
    if (!playbackSpeed.isFinite() || playbackSpeed <= 0f || playbackSpeed == 1f) {
        return PlaybackBufferReserve(ahead)
    }
    val adjusted = ahead.toDouble() / playbackSpeed.toDouble()
    // Long.MAX_VALUE.toDouble() rounds to 2^63. Use a strict bound rather than
    // saturating an unrepresentable estimate and displaying a fictitious value.
    val wall = adjusted.takeIf { it.isFinite() && it >= 0.0 && it < Long.MAX_VALUE.toDouble() }?.toLong()
    return if (wall == null) PlaybackBufferReserve(ahead)
    else PlaybackBufferReserve(ahead, wall, playbackSpeed)
}

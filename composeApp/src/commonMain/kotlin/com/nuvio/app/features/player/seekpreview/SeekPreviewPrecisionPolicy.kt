package com.nuvio.app.features.player.seekpreview

import kotlin.math.max
import kotlin.math.roundToLong

private const val UnknownFrameRateToleranceUs = 250_000L
private const val MinimumPrecisionToleranceUs = 50_000L
private const val MaximumPrecisionToleranceUs = 250_000L
private const val EarlyTimestampRoundingToleranceUs = 1_000L

/**
 * Computes a conservative acceptance window from the actual decoded frame rate.
 * Unknown or invalid frame rates use the fixed maximum window; known rates use
 * max(50 ms, 1.5 frame durations), capped at 250 ms.
 */
internal fun seekPreviewPrecisionToleranceUs(frameRate: Float?): Long {
    val safeRate = frameRate?.takeIf { it.isFinite() && it > 0f } ?: return UnknownFrameRateToleranceUs
    val frameDurationUs = 1_000_000.0 / safeRate.toDouble()
    if (!frameDurationUs.isFinite() || frameDurationUs <= 0.0) return UnknownFrameRateToleranceUs
    val frameDerivedToleranceUs = (frameDurationUs * 1.5).roundToLong()
    return max(MinimumPrecisionToleranceUs, frameDerivedToleranceUs)
        .coerceAtMost(MaximumPrecisionToleranceUs)
}

/**
 * Validates a decoded presentation timestamp against a requested media timestamp.
 * One millisecond of early rounding is allowed; later frames are bounded by [toleranceUs].
 */
internal fun isSeekPreviewPrecisionTimestampUsUsable(
    presentationTimeUs: Long,
    requestedPositionMs: Long,
    toleranceUs: Long,
): Boolean {
    if (presentationTimeUs < 0L || requestedPositionMs < 0L || toleranceUs < 0L) return false
    if (requestedPositionMs > Long.MAX_VALUE / 1_000L) return false

    val requestedPositionUs = requestedPositionMs * 1_000L
    val earliestAcceptedUs = (requestedPositionUs - EarlyTimestampRoundingToleranceUs).coerceAtLeast(0L)
    val latestAcceptedUs = if (toleranceUs > Long.MAX_VALUE - requestedPositionUs) {
        Long.MAX_VALUE
    } else {
        requestedPositionUs + toleranceUs
    }
    return presentationTimeUs in earliestAcceptedUs..latestAcceptedUs
}

/**
 * Conservative admission policy for Android precision decoding. The caller must pass true
 * only when Media3 explicitly signalled SDR transfer and false for absent/unknown transfer info.
 */
internal fun isSeekPreviewPrecisionFormatEligible(
    sampleMimeType: String?,
    codecs: String?,
    hasExplicitSdrTransfer: Boolean,
    hasKnownSdrColorSpace: Boolean,
    hasHdrStaticInfo: Boolean,
    hasDrm: Boolean,
): Boolean {
    if (!hasExplicitSdrTransfer || !hasKnownSdrColorSpace || hasHdrStaticInfo || hasDrm) return false
    val mimeType = sampleMimeType?.trim()?.lowercase().orEmpty()
    val codecTokens = codecs
        ?.split(',')
        ?.map { it.trim().lowercase() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
    if (mimeType.isEmpty() || codecTokens.isEmpty()) return false

    // Dolby Vision may be signalled by the sample MIME type or by a codec string
    // carried alongside a generic HEVC/AV1 sample MIME type.
    if (mimeType == "video/dolby-vision" ||
        codecTokens.any { it.startsWith("dvhe") || it.startsWith("dvh1") || it.startsWith("dva1") }
    ) {
        return false
    }

    val allowedCodecPrefixes = when (mimeType) {
        "video/avc" -> listOf("avc1", "avc3", "h264")
        "video/hevc" -> listOf("hvc1", "hev1", "hevc")
        "video/av01" -> listOf("av01")
        "video/x-vnd.on2.vp9" -> listOf("vp09", "vp9")
        "video/mp4v-es" -> listOf("mp4v")
        else -> return false
    }
    return codecTokens.any { token -> allowedCodecPrefixes.any { prefix -> token.startsWith(prefix) } }
}

internal fun canPublishSeekPreviewPrecisionResult(
    generation: Long,
    currentGeneration: Long,
    disposed: Boolean,
): Boolean = generation == currentGeneration && !disposed

/** Returns null rather than overflowing when converting an output timestamp to the media timeline. */
internal fun seekPreviewAdjustedPresentationTimeUs(
    bufferPresentationTimeUs: Long,
    outputStreamOffsetUs: Long,
): Long? {
    if (outputStreamOffsetUs > 0L && bufferPresentationTimeUs < Long.MIN_VALUE + outputStreamOffsetUs) {
        return null
    }
    if (outputStreamOffsetUs < 0L && bufferPresentationTimeUs > Long.MAX_VALUE + outputStreamOffsetUs) {
        return null
    }
    return bufferPresentationTimeUs - outputStreamOffsetUs
}

/** A policy refusal is permanent for the current source, unlike transient decoder/network errors. */
internal class SeekPreviewPrecisionUnsupportedException(message: String) : IllegalStateException(message)

/** A distant native fallback is still shown, but it does not suppress exact refinement. */
internal fun shouldSeekPreviewPrecisionRun(
    displayedPositionMs: Long?,
    requestedPositionMs: Long,
    maxDistanceMs: Long,
): Boolean = !isSeekPreviewCacheHitUsable(displayedPositionMs, requestedPositionMs, maxDistanceMs)

/** A decoder/player error requires a fresh precision player but does not disqualify the source. */
internal class SeekPreviewPrecisionSourceFailureException(message: String, cause: Throwable) :
    IllegalStateException(message, cause)

/** Completed/no-request output must be released so same-GOP requests can re-arm the renderer. */
internal fun shouldDrainSeekPreviewPrecisionOutput(
    hasActiveRequest: Boolean,
    requestCompleted: Boolean,
    frameAlreadyCaptured: Boolean,
): Boolean = !hasActiveRequest || requestCompleted || frameAlreadyCaptured

/** Precision capture must never use a secure/DRM decoder or a software codec. */
internal fun isSeekPreviewPrecisionDecoderEligible(
    hardwareAccelerated: Boolean,
    softwareOnly: Boolean,
    secure: Boolean,
): Boolean = hardwareAccelerated && !softwareOnly && !secure


/**
 * Main-thread-owned token for the current precision target. Keeping generation and target
 * together prevents a late completion from an older request (including an identical target)
 * from publishing over the latest preview.
 */
internal class SeekPreviewPrecisionRequestGate(
    initialGeneration: Long = 0L,
) {
    init {
        require(initialGeneration >= 0L) { "initial generation must be non-negative" }
    }

    var currentGeneration: Long = initialGeneration
        private set

    var currentTargetPositionMs: Long? = null
        private set

    fun begin(targetPositionMs: Long): Long {
        require(targetPositionMs >= 0L) { "precision target must be non-negative" }
        currentGeneration = nextGeneration(currentGeneration)
        currentTargetPositionMs = targetPositionMs
        return currentGeneration
    }

    fun invalidate(): Long {
        currentGeneration = nextGeneration(currentGeneration)
        currentTargetPositionMs = null
        return currentGeneration
    }

    fun isCurrent(generation: Long, targetPositionMs: Long): Boolean =
        generation == currentGeneration && currentTargetPositionMs == targetPositionMs

    private fun nextGeneration(current: Long): Long =
        if (current == Long.MAX_VALUE) 1L else current + 1L
}


/** Precision extraction is optional work and must yield to primary playback recovery. */
internal fun shouldRunSeekPreviewPrecision(
    enabled: Boolean,
    playbackBuffering: Boolean,
    hasFeed: Boolean,
    disposed: Boolean,
): Boolean = enabled && !playbackBuffering && hasFeed && !disposed

/** Identity-bearing intent for the latest precision request. */
internal class SeekPreviewPrecisionTarget(
    val positionMs: Long,
    val immediate: Boolean,
)

/**
 * Main-thread-owned deferred precision intent. Identity comparison prevents a late completion
 * from an older request (even at the same timestamp) from clearing the newest request.
 */
internal class SeekPreviewPrecisionTargetState {
    private var target: SeekPreviewPrecisionTarget? = null

    fun remember(positionMs: Long, immediate: Boolean): SeekPreviewPrecisionTarget {
        require(positionMs >= 0L) { "precision target must be non-negative" }
        return SeekPreviewPrecisionTarget(positionMs, immediate).also { target = it }
    }

    fun current(): SeekPreviewPrecisionTarget? = target

    fun clearIfCurrent(candidate: SeekPreviewPrecisionTarget): Boolean {
        if (target !== candidate) return false
        target = null
        return true
    }

    fun clear() {
        target = null
    }
}

/** A native frame may cancel delayed precision work only for the target it actually replaces. */
internal fun shouldCancelSeekPreviewResume(
    pendingPrecisionPositionMs: Long?,
    nativeFallbackTargetMs: Long,
): Boolean = pendingPrecisionPositionMs == nativeFallbackTargetMs

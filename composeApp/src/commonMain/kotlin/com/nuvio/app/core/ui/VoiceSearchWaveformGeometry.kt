package com.nuvio.app.core.ui

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val VOICE_SEARCH_WAVEFORM_MIN_SAMPLE_COUNT = 32
internal const val VOICE_SEARCH_WAVEFORM_MAX_SAMPLE_COUNT = 96
internal const val VOICE_SEARCH_WAVEFORM_COMPACT_FRAME_INTERVAL_NANOS = 33_333_333L
internal const val VOICE_SEARCH_WAVEFORM_EXPANDED_FRAME_INTERVAL_NANOS = 16_666_667L

/** Keep the visual substantial inside the pill; density scaling must never shrink its height. */
internal fun voiceSearchWaveformCanvasHeight(trackHeightDp: Float): Float =
    (trackHeightDp - 2f).coerceAtLeast(42f)

internal data class VoiceSearchWaveformPresentation(
    val scale: Float,
    val sampleCount: Int,
    val particleCount: Int,
    val depthBucketCount: Int,
    val frameIntervalNanos: Long,
)

/**
 * Presentation scale comes from the navigation pill's current measured geometry. Smaller pills
 * use fewer path segments and a lower frame target; expanded pills use the full 96-segment detail.
 */
internal fun voiceSearchWaveformUsesContinuousFrameClock(reduceMotion: Boolean): Boolean = !reduceMotion

internal fun voiceSearchWaveformAnimationPhase(phase: Float, reduceMotion: Boolean): Float =
    if (reduceMotion) 0f else phase

internal fun voiceSearchWaveformPresentation(
    scale: Float,
    isExpanded: Boolean = scale >= 0.85f,
): VoiceSearchWaveformPresentation {
    val safeScale = if (scale.isFinite()) scale.coerceIn(1f / 3f, 1f) else 1f / 3f
    val sampleCount = (VOICE_SEARCH_WAVEFORM_MAX_SAMPLE_COUNT * safeScale)
        .roundToInt()
        .coerceIn(VOICE_SEARCH_WAVEFORM_MIN_SAMPLE_COUNT, VOICE_SEARCH_WAVEFORM_MAX_SAMPLE_COUNT)
    val particleCount = (137f * safeScale).roundToInt().coerceIn(36, 137)
    return VoiceSearchWaveformPresentation(
        scale = safeScale,
        sampleCount = sampleCount,
        particleCount = particleCount,
        // Compact pills keep the same 2.5D ribbon language with half the depth-layer draw work.
        depthBucketCount = if (isExpanded) 8 else 4,
        frameIntervalNanos = if (isExpanded) {
            VOICE_SEARCH_WAVEFORM_EXPANDED_FRAME_INTERVAL_NANOS
        } else {
            VOICE_SEARCH_WAVEFORM_COMPACT_FRAME_INTERVAL_NANOS
        },
    )
}

/** Shared exponential audio follower: responsive attack and a longer release to bridge short pauses. */
internal fun smoothVoiceSearchAudioLevel(
    currentLevel: Float,
    targetLevel: Float,
    deltaSeconds: Float,
): Float {
    val current = currentLevel.coerceIn(0f, 1f)
    val target = targetLevel.coerceIn(0f, 1f)
    val timeConstant = if (target > current) 0.060f else 0.320f
    // Do not impose a minimum frame delta: displays above 120 Hz must not accelerate the follower.
    val delta = if (deltaSeconds.isFinite()) deltaSeconds.coerceIn(0f, 1f / 15f) else 0f
    val blend = 1f - exp(-delta / timeConstant)
    return current + (target - current) * blend
}

/**
 * Normalises linear PCM RMS through a shared dBFS window: -60 dBFS is silence and -15 dBFS
 * reaches full visual response. Android recognizer PCM and iOS AVAudioEngine use this same map.
 */
internal fun normalizeVoiceSearchPcmRms(rms: Float): Float {
    val safeRms = if (rms.isFinite()) rms.coerceAtLeast(1e-6f) else 1e-6f
    val decibels = 20f * log10(safeRms)
    return ((decibels + 60f) / 45f).coerceIn(0f, 1f)
}

/**
 * Fallback for Android recognisers that do not deliver onBufferReceived. Android does not
 * promise a calibrated PCM/dBFS unit for rmsdB, so this keeps the existing 1..10 meter mapping.
 */
internal fun normalizeVoiceSearchRecognizerRms(rmsDb: Float): Float {
    val safeRmsDb = if (rmsDb.isFinite()) rmsDb else 1f
    return ((safeRmsDb - 1f) / 9f).coerceIn(0f, 1f)
}

/**
 * Three packet centres move at constant speed around a wrapped horizontal track. Their 120°
 * phase offsets guarantee equal circular spacing; the beam's edge taper hides the wrap at x=0/1.
 */
internal fun voiceSearchPacketCenter(packetIndex: Int, phase: Float): Float {
    val cycle = phase / (2f * PI.toFloat())
    val offset = packetIndex.coerceIn(0, 2).toFloat() / 3f
    val shifted = cycle + offset
    return shifted - floor(shifted)
}

/** A normalised cross-section of one translucent ribbon in the compact voice-search surface. */
internal data class VoiceSearchRibbonPoint(
    val centerY: Float,
    val halfWidth: Float,
    val depth: Float,
)

/** Smooth energy packets that fade at both physical ends of the beam. */
internal fun voiceSearchRibbonEnvelope(progress: Float, phase: Float): Float {
    val position = progress.coerceIn(0f, 1f)
    val firstCenter = voiceSearchPacketCenter(0, phase)
    val secondCenter = voiceSearchPacketCenter(1, phase)
    val thirdCenter = voiceSearchPacketCenter(2, phase)

    val firstDistance = (position - firstCenter) / 0.19f
    val secondDistance = (position - secondCenter) / 0.19f
    val thirdDistance = (position - thirdCenter) / 0.19f
    val packetEnvelope = max(
        exp(-(firstDistance * firstDistance)),
        max(
            exp(-(secondDistance * secondDistance)),
            exp(-(thirdDistance * thirdDistance)),
        ),
    )
    val edgeTaper = sin(PI.toFloat() * position).coerceAtLeast(0f)
    return (0.42f + packetEnvelope * 0.58f) * edgeTaper
}

/** Precomputes the phase-dependent packet envelope once per frame. All six ribbons share it. */
internal fun fillVoiceSearchRibbonEnvelopeSamples(
    phase: Float,
    envelopeSamples: FloatArray,
    sampleCount: Int = (envelopeSamples.size - 1).coerceAtLeast(1),
) {
    if (envelopeSamples.isEmpty()) return
    val maximumSegments = (envelopeSamples.size - 1).coerceAtLeast(0)
    if (maximumSegments == 0) {
        envelopeSamples[0] = voiceSearchRibbonEnvelope(0f, phase)
        return
    }
    val activeSegments = sampleCount.coerceIn(1, maximumSegments)
    for (sample in 0..activeSegments) {
        envelopeSamples[sample] = voiceSearchRibbonEnvelope(
            progress = sample.toFloat() / activeSegments,
            phase = phase,
        )
    }
}

/** Local depth wave: front/back order changes along each ribbon, not once per whole strand. */
internal fun voiceSearchRibbonDepth(progress: Float, strand: Int, phase: Float): Float {
    val position = progress.coerceIn(0f, 1f)
    return sin(position * PI.toFloat() * 2.4f + phase + strand.toFloat() * 2.1f)
}

/**
 * View-facing highlight response for a ribbon segment. The 2D curve tangent supplies the
 * surface normal in the canvas plane; depth selects which side of the folded ribbon faces camera.
 * This is deliberately deterministic and allocation-free so it can be evaluated per segment.
 */
internal fun voiceSearchRibbonSpecular(slope: Float, depth: Float, strand: Int): Float {
    val safeSlope = if (slope.isFinite()) slope.coerceIn(-8f, 8f) else 0f
    val safeDepth = if (depth.isFinite()) depth.coerceIn(-1f, 1f) else 0f
    val normalFacing = 1f / kotlin.math.sqrt(1f + safeSlope * safeSlope)
    val frontFacing = ((safeDepth + 1f) * 0.5f).coerceIn(0f, 1f)
    val strandLightBias = 0.90f + (strand.coerceIn(0, 5) * 0.02f)
    val highlight = (normalFacing * frontFacing * strandLightBias).coerceIn(0f, 1f)
    return highlight * highlight * highlight * highlight
}

/** Perspective scale keeps near-facing folds visually broader than folds receding behind them. */
internal fun voiceSearchRibbonPerspective(depth: Float): Float {
    val safeDepth = if (depth.isFinite()) depth.coerceIn(-1f, 1f) else 0f
    return 0.88f + (safeDepth + 1f) * 0.06f
}


/**
 * Local light energy coupled to the microphone envelope and the travelling ambient packet field.
 * Microphone silence leaves the ambient layer active; speech intensifies its illumination.
 */
internal fun voiceSearchGlassLightIntensity(
    inputLevel: Float,
    progress: Float,
    phase: Float,
): Float {
    val safeLevel = if (inputLevel.isFinite()) inputLevel.coerceIn(0f, 1f) else 0f
    val safeProgress = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    val safePhase = if (phase.isFinite()) phase else 0f
    return (voiceSearchRibbonStrength(safeLevel) *
        voiceSearchRibbonEnvelope(safeProgress, safePhase)).coerceIn(0f, 1f)
}

/** Packet-following reflection envelope for the upper/lower inner glass bevels. */
internal fun voiceSearchGlassReflectionEnvelope(
    progress: Float,
    phase: Float,
    inputLevel: Float,
): Float {
    val safeProgress = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    val light = voiceSearchGlassLightIntensity(inputLevel, safeProgress, phase)
    return (light * (0.34f + 0.66f * voiceSearchParticleEnvelope(safeProgress)))
        .coerceIn(0f, 1f)
}

/** The broader particle veil echoes the second reference while remaining attached to the beam. */
internal fun voiceSearchParticleEnvelope(progress: Float): Float {
    val position = progress.coerceIn(0f, 1f)
    val centered = (position - 0.5f) / 0.37f
    return exp(-(centered * centered)) *
        sin(PI.toFloat() * position).coerceAtLeast(0f)
}

private fun ribbonCenterY(
    strength: Float,
    position: Float,
    strand: Float,
    phase: Float,
    envelope: Float,
): Float {
    val carrier = sin(
        position * PI.toFloat() * (2.65f + strand * 0.16f) +
            phase + strand * 1.12f,
    )
    val detail = sin(
        position * PI.toFloat() * 5.1f +
            phase * 2f + strand * 0.93f,
    ) * 0.22f
    val fold = 0.62f + 0.38f * sin(
        position * PI.toFloat() * 2.4f +
            phase + strand * 0.72f,
    )
    val amplitude = 0.052f + strength * 0.245f
    val layerOffset = (strand - 1.5f) * 0.032f * strength
    return 0.5f +
        (carrier + detail) * amplitude * envelope * fold +
        layerOffset * envelope
}

private fun ribbonHalfWidth(
    strength: Float,
    strand: Float,
    phase: Float,
    envelope: Float,
): Float {
    val thicknessPulse = 0.68f + 0.32f * (
        0.5f + 0.5f * sin(phase * 2f + strand * 1.7f)
    )
    val strandThickness = 0.82f + 0.18f * (strand % 2f)
    return (0.019f + strength * 0.088f) *
        envelope * thicknessPulse * strandThickness
}

/** Perceptual gain shared by the point and sampled geometry paths. */
internal fun voiceSearchRibbonStrength(inputLevel: Float): Float =
    inputLevel.coerceIn(0f, 1f).pow(0.58f)

/** Keeps the beam visibly alive at silence and maps microphone energy into the remaining range. */
internal fun voiceSearchAmbientStrength(inputLevel: Float): Float {
    val safeLevel = if (inputLevel.isFinite()) inputLevel.coerceIn(0f, 1f) else 0f
    return 0.16f + voiceSearchRibbonStrength(safeLevel) * 0.84f
}

/** Fills caller-owned buffers without short-lived geometry objects per sample. */
internal fun fillVoiceSearchRibbonSamples(
    inputStrength: Float,
    strand: Int,
    phase: Float,
    envelopeSamples: FloatArray,
    centerSamples: FloatArray,
    halfWidthSamples: FloatArray,
    sampleCount: Int = (minOf(centerSamples.size, halfWidthSamples.size, envelopeSamples.size) - 1)
        .coerceAtLeast(1),
): Float {
    val strength = inputStrength.coerceIn(0f, 1f)
    val strandValue = strand.toFloat()
    val pointCapacity = minOf(centerSamples.size, halfWidthSamples.size, envelopeSamples.size)
    if (pointCapacity == 0) return voiceSearchRibbonDepth(0.5f, strand, phase)
    if (pointCapacity == 1) {
        centerSamples[0] = 0.5f
        halfWidthSamples[0] = 0f
        return voiceSearchRibbonDepth(0.5f, strand, phase)
    }
    val activeSegments = sampleCount.coerceIn(1, pointCapacity - 1)

    for (sample in 0..activeSegments) {
        val position = sample.toFloat() / activeSegments
        val envelope = envelopeSamples[sample]
        centerSamples[sample] = ribbonCenterY(
            strength = strength,
            position = position,
            strand = strandValue,
            phase = phase,
            envelope = envelope,
        )
        halfWidthSamples[sample] = ribbonHalfWidth(
            strength = strength,
            strand = strandValue,
            phase = phase,
            envelope = envelope,
        )
    }

    return voiceSearchRibbonDepth(0.5f, strand, phase)
}

/** Single-point contract used by deterministic geometry tests. */
internal fun voiceSearchRibbonPoint(
    inputLevel: Float,
    progress: Float,
    strand: Int,
    phase: Float,
): VoiceSearchRibbonPoint {
    val position = progress.coerceIn(0f, 1f)
    val strandValue = strand.toFloat()
    val strength = voiceSearchRibbonStrength(inputLevel)
    val envelope = voiceSearchRibbonEnvelope(position, phase)

    return VoiceSearchRibbonPoint(
        centerY = ribbonCenterY(strength, position, strandValue, phase, envelope),
        halfWidth = ribbonHalfWidth(strength, strandValue, phase, envelope),
        depth = voiceSearchRibbonDepth(position, strand, phase),
    )
}

/** Retained for the existing waveform geometry contract. */
internal fun voiceSearchWaveformDisplacement(
    inputLevel: Float,
    progress: Float,
    strand: Float,
    phase: Float,
): Float = voiceSearchRibbonPoint(
    inputLevel = inputLevel,
    progress = progress,
    strand = strand.toInt(),
    phase = phase,
).centerY - 0.5f

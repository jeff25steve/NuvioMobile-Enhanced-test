package com.nuvio.app.core.ui

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val VOICE_SEARCH_WAVEFORM_RIBBON_COUNT = 4
internal const val VOICE_SEARCH_WAVEFORM_MIN_SAMPLE_COUNT = 32
internal const val VOICE_SEARCH_WAVEFORM_ATTACK_SECONDS = 0.050f
internal const val VOICE_SEARCH_WAVEFORM_RELEASE_SECONDS = 0.185f
internal const val VOICE_SEARCH_WAVEFORM_PACKET_SIGMA = 0.15f
internal const val VOICE_SEARCH_WAVEFORM_PACKET_BASELINE = 0.18f
internal const val VOICE_SEARCH_WAVEFORM_MAX_SAMPLE_COUNT = 96
internal const val VOICE_SEARCH_WAVEFORM_COMPACT_FRAME_INTERVAL_NANOS = 33_333_333L
internal const val VOICE_SEARCH_WAVEFORM_EXPANDED_FRAME_INTERVAL_NANOS = 16_666_667L

/** Keep the ribbon centred inside the existing pill without turning it into a full-height blur. */
internal fun voiceSearchWaveformCanvasHeight(trackHeightDp: Float): Float {
    val safeTrackHeight = if (trackHeightDp.isFinite()) trackHeightDp.coerceAtLeast(0f) else 64f
    return (safeTrackHeight * 0.5f).coerceIn(22f, 30f)
}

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

/** Balanced depth lanes shared by Android, the iOS fallback, and the Metal shader. */
internal fun voiceSearchRibbonLayerOffset(strand: Int): Float =
    (strand.coerceIn(0, VOICE_SEARCH_WAVEFORM_RIBBON_COUNT - 1) - 1.5f) * 0.045f

/** Density-independent radius cycle for the deterministic particle veil. */
internal fun voiceSearchParticleRadiusDp(particleIndex: Int): Float =
    when (((particleIndex % 4) + 4) % 4) {
        0 -> 0.58f
        1 -> 0.74f
        2 -> 0.90f
        else -> 1.06f
    }

/** Shared exponential audio follower: spec-matched attack and release bridge natural pauses. */
internal fun smoothVoiceSearchAudioLevel(
    currentLevel: Float,
    targetLevel: Float,
    deltaSeconds: Float,
): Float {
    val current = currentLevel.coerceIn(0f, 1f)
    val target = targetLevel.coerceIn(0f, 1f)
    val timeConstant = if (target > current) {
        VOICE_SEARCH_WAVEFORM_ATTACK_SECONDS
    } else {
        VOICE_SEARCH_WAVEFORM_RELEASE_SECONDS
    }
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
    // Start the wrapped track with a visible packet at the midpoint and equal side packets.
    val shifted = cycle + 1f / 6f + offset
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
    return voiceSearchRibbonEnvelopeAt(
        position = position,
        firstCenter = voiceSearchPacketCenter(0, phase),
        secondCenter = voiceSearchPacketCenter(1, phase),
        thirdCenter = voiceSearchPacketCenter(2, phase),
    )
}

private fun voiceSearchRibbonEnvelopeAt(
    position: Float,
    firstCenter: Float,
    secondCenter: Float,
    thirdCenter: Float,
): Float {
    val firstDistance = (position - firstCenter) / VOICE_SEARCH_WAVEFORM_PACKET_SIGMA
    val secondDistance = (position - secondCenter) / VOICE_SEARCH_WAVEFORM_PACKET_SIGMA
    val thirdDistance = (position - thirdCenter) / VOICE_SEARCH_WAVEFORM_PACKET_SIGMA
    val packetEnvelope = max(
        exp(-(firstDistance * firstDistance)),
        max(
            exp(-(secondDistance * secondDistance)),
            exp(-(thirdDistance * thirdDistance)),
        ),
    )
    val edgeTaper = sin(PI.toFloat() * position).coerceAtLeast(0f)
    return (
        VOICE_SEARCH_WAVEFORM_PACKET_BASELINE +
            packetEnvelope * (1f - VOICE_SEARCH_WAVEFORM_PACKET_BASELINE)
        ) * edgeTaper
}

/** Precomputes the phase-dependent packet envelope once per frame. All four ribbons share it. */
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
    // Packet centres are constant for the complete frame; don't recompute their wrapping
    // and floor operations for every horizontal sample.
    val firstCenter = voiceSearchPacketCenter(0, phase)
    val secondCenter = voiceSearchPacketCenter(1, phase)
    val thirdCenter = voiceSearchPacketCenter(2, phase)
    for (sample in 0..activeSegments) {
        envelopeSamples[sample] = voiceSearchRibbonEnvelopeAt(
            position = sample.toFloat() / activeSegments,
            firstCenter = firstCenter,
            secondCenter = secondCenter,
            thirdCenter = thirdCenter,
        )
    }
}

/**
 * Eases the packet-light envelope for ribbon displacement only. Thickness and glow continue
 * to use the tighter packet envelope, while this broader response keeps the underlying silk
 * visibly flowing between packets. The quadratic ease preserves a smooth zero at each edge.
 */
internal fun voiceSearchRibbonShapeEnvelope(envelope: Float): Float {
    val safeEnvelope = if (envelope.isFinite()) envelope.coerceIn(0f, 1f) else 0f
    return safeEnvelope * (2f - safeEnvelope)
}

/** Local depth wave: front/back order changes along each ribbon, not once per whole strand. */
/** Integer temporal harmonics keep all four ribbons fluid and phase-continuous at loop wrap. */
internal fun voiceSearchRibbonTemporalHarmonic(strand: Int): Float =
    (strand.coerceIn(0, VOICE_SEARCH_WAVEFORM_RIBBON_COUNT - 1) + 1).toFloat()

internal fun voiceSearchRibbonDepth(progress: Float, strand: Int, phase: Float): Float {
    val position = progress.coerceIn(0f, 1f)
    val temporalPhase = phase * voiceSearchRibbonTemporalHarmonic(strand)
    return sin(position * PI.toFloat() * 2.4f + temporalPhase + strand.toFloat() * 2.1f)
}


/**
 * Precomputes the ribbon depth on the sample grid and at segment midpoints. The Android Canvas
 * renderer reuses these buffers so neighbouring slopes, local depth buckets and particles read
 * the same phase sample instead of evaluating the same sine repeatedly within one frame.
 *
 * Only the active prefix is written; callers can keep a fixed-size buffer across compact/expanded
 * transitions without clearing or allocating a new array each frame.
 */
internal fun fillVoiceSearchRibbonDepthSamples(
    strand: Int,
    phase: Float,
    sampleDepths: FloatArray,
    midpointDepths: FloatArray,
    sampleCount: Int = minOf(sampleDepths.size - 1, midpointDepths.size).coerceAtLeast(1),
) {
    if (sampleDepths.isEmpty()) return
    val maximumSegments = minOf(
        (sampleDepths.size - 1).coerceAtLeast(0),
        midpointDepths.size,
    )
    if (maximumSegments == 0) {
        sampleDepths[0] = voiceSearchRibbonDepth(0f, strand, phase)
        return
    }

    val activeSegments = sampleCount.coerceIn(1, maximumSegments)
    for (sample in 0..activeSegments) {
        sampleDepths[sample] = voiceSearchRibbonDepth(
            progress = sample.toFloat() / activeSegments,
            strand = strand,
            phase = phase,
        )
    }
    for (segment in 0 until activeSegments) {
        midpointDepths[segment] = voiceSearchRibbonDepth(
            progress = (segment + 0.5f) / activeSegments,
            strand = strand,
            phase = phase,
        )
    }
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
    val strandLightBias = 0.90f + (strand.coerceIn(0, VOICE_SEARCH_WAVEFORM_RIBBON_COUNT - 1) * 0.02f)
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
    val index = strand.toInt().coerceIn(0, VOICE_SEARCH_WAVEFORM_RIBBON_COUNT - 1)
    val temporalPhase = phase * voiceSearchRibbonTemporalHarmonic(index)
    // Each strand has its own spatial frequency and loop-safe temporal harmonic. Integer
    // harmonics preserve a seamless 2π loop while producing fluid, non-repeating crossings.
    val carrier = sin(
        position * PI.toFloat() * (2.45f + strand * 0.18f) +
            temporalPhase + strand * 1.12f,
    )
    val detail = sin(
        position * PI.toFloat() * (4.8f + strand * 0.32f) +
            temporalPhase * 2f + strand * 0.93f,
    ) * 0.22f
    val fold = 0.62f + 0.38f * sin(
        position * PI.toFloat() * (2.2f + strand * 0.12f) +
            temporalPhase + strand * 0.72f,
    )
    val motionEnvelope = voiceSearchRibbonShapeEnvelope(envelope)
    val amplitude = 0.058f + strength * 0.245f
    // Keep a little lane separation in the quiet state; speech opens the braid further.
    val layerOffset = voiceSearchRibbonLayerOffset(index) * (0.28f + strength * 0.72f)
    return 0.5f +
        (carrier + detail) * amplitude * motionEnvelope * fold +
        layerOffset * motionEnvelope
}

private fun ribbonHalfWidth(
    strength: Float,
    strand: Float,
    phase: Float,
    envelope: Float,
): Float {
    val temporalHarmonic = voiceSearchRibbonTemporalHarmonic(strand.toInt())
    val thicknessPulse = 0.68f + 0.32f * (
        0.5f + 0.5f * sin(phase * (temporalHarmonic + 1f) + strand * 1.7f)
    )
    val strandThickness = 0.82f + 0.18f * (strand % 2f)
    return (0.032f + strength * 0.120f) *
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

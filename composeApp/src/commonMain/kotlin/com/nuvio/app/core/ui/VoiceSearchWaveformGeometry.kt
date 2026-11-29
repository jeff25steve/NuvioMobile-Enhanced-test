package com.nuvio.app.core.ui

import kotlin.math.PI
import kotlin.math.exp

/** Matches the native iOS exponential amplitude follower (50 ms attack, 185 ms release). */
internal fun smoothVoiceSearchAudioLevel(
    currentLevel: Float,
    targetLevel: Float,
    deltaSeconds: Float,
): Float {
    val current = currentLevel.coerceIn(0f, 1f)
    val target = targetLevel.coerceIn(0f, 1f)
    val timeConstant = if (target > current) 0.050f else 0.185f
    val delta = deltaSeconds.coerceIn(1f / 120f, 1f / 15f)
    val blend = 1f - exp(-delta / timeConstant)
    return current + (target - current) * blend
}
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * A normalized cross-section of one translucent ribbon in the compact voice-search surface.
 *
 * The geometry is intentionally 2.5D: the closed ribbon has a filled body, variable thickness,
 * a moving depth order, a specular upper rim and a shaded lower rim. It is not a 3D mesh renderer.
 */
internal data class VoiceSearchRibbonPoint(
    val centerY: Float,
    val halfWidth: Float,
    val depth: Float,
)

/**
 * Three narrow energy packets travel along the continuous filament. Their positions use
 * sinusoidal paths with phase offsets, so the packets move without a wrap discontinuity.
 */
internal fun voiceSearchRibbonEnvelope(progress: Float, phase: Float): Float {
    val position = progress.coerceIn(0f, 1f)
    val firstCenter = 0.5f + 0.42f * sin(phase)
    val secondCenter = 0.5f + 0.42f * sin(phase + 2.0943951f)
    val thirdCenter = 0.5f + 0.42f * sin(phase + 4.1887902f)

    val firstDistance = (position - firstCenter) / 0.12f
    val secondDistance = (position - secondCenter) / 0.12f
    val thirdDistance = (position - thirdCenter) / 0.12f
    val packetEnvelope = max(
        exp(-(firstDistance * firstDistance)),
        max(
            exp(-(secondDistance * secondDistance)),
            exp(-(thirdDistance * thirdDistance)),
        ),
    )
    val edgeTaper = sin(PI.toFloat() * position).coerceAtLeast(0f)
    return packetEnvelope * edgeTaper
}

/**
 * Precomputes the phase-dependent packet envelope once per frame. All four ribbons share it.
 */
internal fun fillVoiceSearchRibbonEnvelopeSamples(
    phase: Float,
    envelopeSamples: FloatArray,
) {
    val denominator = (envelopeSamples.size - 1).coerceAtLeast(1).toFloat()
    for (sample in envelopeSamples.indices) {
        envelopeSamples[sample] = voiceSearchRibbonEnvelope(
            progress = sample.toFloat() / denominator,
            phase = phase,
        )
    }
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
    val amplitude = 0.016f + strength * 0.105f
    val layerOffset = (strand - 1.5f) * 0.014f * strength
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
    return (0.0035f + strength * 0.026f) *
        envelope * thicknessPulse * strandThickness
}

/** Perceptual gain shared by the point and sampled geometry paths. */
internal fun voiceSearchRibbonStrength(inputLevel: Float): Float =
    inputLevel.coerceIn(0f, 1f).pow(0.58f)

/**
 * Fills caller-owned sample arrays without creating a short-lived geometry object per sample.
 * [inputStrength] is the already clamped perceptual gain, and [envelopeSamples] is shared across
 * all strands for the current phase.
 *
 * Returns the strand's periodic depth value for the caller's preallocated draw-order buffer.
 */
internal fun fillVoiceSearchRibbonSamples(
    inputStrength: Float,
    strand: Int,
    phase: Float,
    envelopeSamples: FloatArray,
    centerSamples: FloatArray,
    halfWidthSamples: FloatArray,
): Float {
    val strength = inputStrength.coerceIn(0f, 1f)
    val strandValue = strand.toFloat()
    val sampleCount = minOf(centerSamples.size, halfWidthSamples.size, envelopeSamples.size)
    val denominator = (sampleCount - 1).coerceAtLeast(1).toFloat()

    for (sample in 0 until sampleCount) {
        val position = sample.toFloat() / denominator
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

    return sin(phase + strandValue * 2.1f)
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
        depth = sin(phase + strandValue * 2.1f),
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

package com.nuvio.app.core.ui

import kotlin.math.PI
import kotlin.math.exp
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
 * Shared procedural geometry for Android and iOS. All coordinates are normalized so both
 * platform renderers can map the same surface into their native drawing bounds.
 *
 * Integer phase multipliers keep every property periodic over a full 2π animation cycle.
 */
internal fun voiceSearchRibbonPoint(
    inputLevel: Float,
    progress: Float,
    strand: Int,
    phase: Float,
): VoiceSearchRibbonPoint {
    val position = progress.coerceIn(0f, 1f)
    val index = strand.toFloat()
    val strength = inputLevel.coerceIn(0f, 1f).pow(0.58f)
    val centred = (position - 0.5f) / 0.37f
    val envelope = exp(-(centred * centred)) *
        sin(PI.toFloat() * position).coerceAtLeast(0f)

    val carrier = sin(
        position * PI.toFloat() * (2.65f + index * 0.16f) +
            phase + index * 1.12f,
    )
    val detail = sin(
        position * PI.toFloat() * 5.1f +
            phase * 2f + index * 0.93f,
    ) * 0.22f
    val fold = 0.62f + 0.38f * sin(
        position * PI.toFloat() * 2.4f +
            phase + index * 0.72f,
    )

    // Speech raises the ribbons into separate depth lanes. Silence gathers them back to one line.
    val amplitude = 0.018f + strength * 0.265f
    val layerOffset = (index - 1.5f) * 0.014f * strength
    val centerY = 0.5f +
        (carrier + detail) * amplitude * envelope * fold +
        layerOffset * envelope

    // Thickness is a real filled surface, not just a thicker centreline stroke.
    val thicknessPulse = 0.68f + 0.32f * (
        0.5f + 0.5f * sin(phase * 2f + index * 1.7f)
    )
    val strandThickness = 0.82f + 0.18f * (index % 2f)
    val halfWidth = (0.0045f + strength * 0.036f) *
        envelope * thicknessPulse * strandThickness

    return VoiceSearchRibbonPoint(
        centerY = centerY,
        halfWidth = halfWidth,
        depth = sin(phase + index * 2.1f),
    )
}

/** Retained for the existing geometry contract while the renderer now draws filled ribbons. */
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

package com.nuvio.app.core.ui

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Normalized vertical displacement for one strand of the voice-search wave.
 *
 * Integer phase multipliers make a full 2π cycle periodic. The Gaussian centre weighting
 * and sine edge taper keep the strands gathered into the horizontal energy filament.
 */
internal fun voiceSearchWaveformDisplacement(
    inputLevel: Float,
    progress: Float,
    strand: Float,
    phase: Float,
): Float {
    val normalizedLevel = inputLevel.coerceIn(0f, 1f)
    val position = progress.coerceIn(0f, 1f)
    val centred = (position - 0.5f) / 0.34f
    val envelope = exp(-(centred * centred)) *
        sin(PI * position).toFloat().coerceAtLeast(0f)
    val strength = normalizedLevel.pow(0.60f)
    val amplitude = 0.015f + strength * 0.16f

    val carrier = sin(
        position * PI.toFloat() * (3.15f + strand * 0.18f) +
            phase + strand * 0.92f,
    )
    val detail = sin(
        position * PI.toFloat() * 5.4f +
            phase * 2f + strand * 1.27f,
    ) * 0.22f
    val fold = 0.56f + 0.44f * sin(
        position * PI.toFloat() * 2.6f +
            phase + strand * 0.38f,
    )
    return (carrier + detail) * amplitude * envelope * fold
}

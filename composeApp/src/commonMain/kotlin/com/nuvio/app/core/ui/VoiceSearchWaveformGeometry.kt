package com.nuvio.app.core.ui

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Normalized vertical displacement for one strand of the voice-search wave.
 * The envelope keeps the strands gathered into a fine energy line at both ends.
 */
internal fun voiceSearchWaveformDisplacement(
    inputLevel: Float,
    progress: Float,
    strand: Float,
    phase: Float,
): Float {
    val normalizedLevel = inputLevel.coerceIn(0f, 1f)
    val position = progress.coerceIn(0f, 1f)
    val envelope = sin(PI * position).toFloat().coerceAtLeast(0f).pow(1.2f)
    val energy = sqrt(normalizedLevel)
    val amplitude = 0.012f + energy * 0.34f
    val angle = (position * 2.6f * PI).toFloat() + phase + strand * 0.72f
    return sin(angle) * amplitude * envelope
}

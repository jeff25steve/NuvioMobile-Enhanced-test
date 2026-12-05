package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Keep Android on the approved shared Compose Canvas renderer.
 *
 * VoiceSearchWaveform owns cached ribbon paths, eight local depth buckets, gradients and the
 * deterministic particle veil. A full-surface RuntimeShader bypassed that richer path renderer
 * on Android 13+ and diverged from the approved cross-platform geometry.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal actual fun rememberVoiceSearchGpuWaveformModifier(
    level: State<Float>,
    phase: State<Float>,
    visualScale: Float,
    tint: Color,
): Modifier = Modifier

package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * iOS owns the native Metal/Core Graphics waveform. Keep the Compose fallback for any
 * Compose-hosted surface that does not use that native navigation renderer.
 */
@Composable
internal actual fun rememberVoiceSearchGpuWaveformModifier(
    level: State<Float>,
    phase: State<Float>,
    visualScale: Float,
    tint: Color,
): Modifier = Modifier

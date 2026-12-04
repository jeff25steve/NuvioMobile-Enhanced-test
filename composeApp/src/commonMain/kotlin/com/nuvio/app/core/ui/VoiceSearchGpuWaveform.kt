package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Draws the Android native shader waveform when supported. Other platforms keep their
 * established native renderer or the shared Compose Canvas fallback.
 */
@Composable
internal expect fun rememberVoiceSearchGpuWaveformModifier(
    level: State<Float>,
    phase: State<Float>,
    visualScale: Float,
    tint: Color,
): Modifier

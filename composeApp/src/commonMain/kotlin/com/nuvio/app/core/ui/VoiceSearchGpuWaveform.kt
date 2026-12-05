package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Optional platform-specific waveform overlay. The shared Compose Canvas remains the
 * authoritative path renderer; platform actuals may return an overlay only when it preserves
 * the approved geometry and visual behaviour.
 */
@Composable
internal expect fun rememberVoiceSearchGpuWaveformModifier(
    level: State<Float>,
    phase: State<Float>,
    visualScale: Float,
    tint: Color,
): Modifier

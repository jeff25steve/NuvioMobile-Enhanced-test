package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Applies a platform-native bloom pass to the waveform when a programmable GPU path is
 * available. Platforms without a dedicated post-process keep the shared Canvas renderer.
 */
@Composable
internal expect fun rememberVoiceSearchGpuBloomModifier(): Modifier

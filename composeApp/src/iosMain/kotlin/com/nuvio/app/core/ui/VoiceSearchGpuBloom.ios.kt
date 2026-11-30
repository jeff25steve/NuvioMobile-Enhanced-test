package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * iOS 26's native navigation surface owns its Metal waveform renderer. Older Compose-hosted
 * surfaces retain the shared Canvas renderer instead of attempting to run Android AGSL.
 */
@Composable
internal actual fun rememberVoiceSearchGpuBloomModifier(): Modifier = Modifier

package com.nuvio.app.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow

private val voiceSearchWaveformProfile = floatArrayOf(0.3f, 0.52f, 0.76f, 1f, 0.76f, 0.52f, 0.3f)

@Composable
internal fun VoiceSearchWaveform(
    level: StateFlow<Float>,
    onCancel: (() -> Unit)? = null,
    accessibilityDescription: String = "Voice search active. Say a movie or TV show title.",
    modifier: Modifier = Modifier,
) {
    // Keep high-frequency microphone levels isolated to this small leaf, not the whole tab bar.
    val currentLevel by level.collectAsStateWithLifecycle()
    val reduceMotion = systemReduceMotionEnabled
    val waveformColor = MaterialTheme.nuvio.colors.accent
    val animatedLevel by animateFloatAsState(
        targetValue = if (reduceMotion) 0.38f else currentLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 90),
        label = "voice_search_audio_level",
    )
    Box(
        modifier = modifier
            .width(104.dp)
            .height(48.dp)
            .then(
                if (onCancel != null) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = "Cancel voice search",
                        onClick = onCancel,
                    )
                } else {
                    Modifier
                },
            )
            .semantics {
                contentDescription = accessibilityDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.width(96.dp).height(30.dp)) {
            val barWidth = size.width * 0.065f
            val gap = (size.width - barWidth * voiceSearchWaveformProfile.size) /
                (voiceSearchWaveformProfile.size - 1)
            voiceSearchWaveformProfile.forEachIndexed { index, base ->
                val pulse = (animatedLevel * (0.72f + base * 0.28f)).coerceIn(0f, 1f)
                val barHeight = size.height * (0.14f + pulse * 0.78f)
                val x = index * (barWidth + gap)
                drawRoundRect(
                    color = waveformColor,
                    topLeft = Offset(x, (size.height - barHeight) / 2f),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth, barWidth),
                )
            }
        }
    }
}

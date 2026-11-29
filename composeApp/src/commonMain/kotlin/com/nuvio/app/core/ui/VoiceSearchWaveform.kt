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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

private val voiceSearchWaveColors = listOf(
    Color(0xFF48DFFF),
    Color(0xFF438DFF),
    Color(0xFF9B78FF),
    Color(0xFFFF72CF),
    Color(0xFF55E7D2),
)

private val voiceSearchWaveGlow = listOf(
    Color(0xFF37D8FF).copy(alpha = 0.30f),
    Color(0xFF548CFF).copy(alpha = 0.30f),
    Color(0xFFB06CFF).copy(alpha = 0.26f),
    Color(0xFFFF70CF).copy(alpha = 0.22f),
)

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
    val waveformAccent = MaterialTheme.nuvio.colors.accent
    val animatedLevel by animateFloatAsState(
        targetValue = currentLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 64),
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
            val centerY = size.height / 2f
            val levelEnergy = sqrt(animatedLevel.coerceIn(0f, 1f))
            val phase = if (reduceMotion) 0f else animatedLevel * 1.7f
            val waveBrush = Brush.horizontalGradient(voiceSearchWaveColors)
            val glowBrush = Brush.horizontalGradient(voiceSearchWaveGlow)

            // Fine, phase-shifted strands create the flowing interference pattern.
            for (strand in 0..4) {
                val path = Path()
                for (sample in 0..48) {
                    val progress = sample / 48f
                    val displacement = voiceSearchWaveformDisplacement(
                        inputLevel = animatedLevel,
                        progress = progress,
                        strand = strand.toFloat(),
                        phase = phase,
                    )
                    val y = centerY + displacement * size.height * 0.5f
                    val x = progress * size.width
                    if (sample == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }

                // A restrained bloom sits behind a crisp hairline, inside the unchanged glass.
                drawPath(
                    path = path,
                    brush = glowBrush,
                    style = Stroke(width = 5.2f, cap = StrokeCap.Round),
                )
                drawPath(
                    path = path,
                    brush = waveBrush,
                    alpha = 0.72f - strand * 0.075f,
                    style = Stroke(width = if (strand == 2) 1.35f else 1.05f, cap = StrokeCap.Round),
                )
            }

            // The central energy line keeps the visualization legible at very low input levels.
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(
                        Color(0xFF2D9CFF).copy(alpha = 0.18f),
                        waveformAccent.copy(alpha = 0.82f),
                        Color(0xFF46E7FF).copy(alpha = 0.48f),
                    ),
                ),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 0.85f,
            )

            // Sparse colour flecks gather around the live signal instead of looping independently.
            for (particle in 0 until 22) {
                val progress = (particle * 0.6180339f) % 1f
                val envelope = sin(PI.toFloat() * progress).coerceAtLeast(0f)
                val spread = (0.8f + levelEnergy * 10.5f) * envelope
                val particlePhase = particle * 1.73f + phase * 1.4f
                val y = centerY + sin(particlePhase) * spread
                val x = progress * size.width
                val alpha = (0.08f + levelEnergy * 0.46f) * envelope
                drawCircle(
                    color = voiceSearchWaveColors[particle % voiceSearchWaveColors.size].copy(alpha = alpha),
                    radius = 0.45f + (particle % 3) * 0.22f,
                    center = Offset(x, y),
                )
            }
        }
    }
}

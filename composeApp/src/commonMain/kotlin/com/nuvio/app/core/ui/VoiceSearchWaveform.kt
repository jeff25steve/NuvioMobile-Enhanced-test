package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

private const val WAVEFORM_STRAND_COUNT = 4
private const val WAVEFORM_SAMPLE_COUNT = 52

/**
 * A compact, audio-level-reactive light wave inspired by the supplied Siri-style references.
 *
 * The thin horizontal energy line remains visible at rest. Four translucent strands braid
 * around its centre and a few fine particles catch the light as the microphone level rises.
 * The animation is deliberately procedural: the platform recognisers currently expose an
 * amplitude envelope, not a frequency spectrum, so no spectrum data is fabricated.
 */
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
    val animatedLevel = remember { Animatable(0f) }
    LaunchedEffect(currentLevel, reduceMotion) {
        val target = currentLevel.coerceIn(0f, 1f).pow(0.60f)
        if (reduceMotion) {
            animatedLevel.snapTo(target)
        } else {
            // Attack quickly on speech, then let the trailing light decay more gently on pauses.
            animatedLevel.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = if (target > animatedLevel.value) 52 else 180,
                    easing = LinearEasing,
                ),
            )
        }
    }

    // The continuous phase exists only while the listening surface is composed. Reduce Motion
    // freezes the strand geometry while the live amplitude can still change the wave height.
    val phase = remember { Animatable(0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            phase.snapTo(0f)
        } else {
            while (true) {
                phase.animateTo(
                    targetValue = (PI * 2.0).toFloat(),
                    animationSpec = tween(durationMillis = 4_800, easing = LinearEasing),
                )
                phase.snapTo(0f)
            }
        }
    }

    val paths = remember { Array(WAVEFORM_STRAND_COUNT) { Path() } }
    val particleColors = remember(waveformColor) {
        listOf(
            waveformColor,
            Color(0xFF65DFFF),
            Color(0xFF9A89FF),
            Color(0xFFF0A0DC),
            Color(0xFFFFC66C),
        )
    }
    val strandColors = remember(waveformColor) {
        listOf(
            waveformColor,
            Color(0xFF65DFFF),
            Color(0xFF9A89FF),
            Color(0xFFF0A0DC),
        )
    }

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
            val strength = animatedLevel.value.coerceIn(0f, 1f)
            val phaseValue = if (reduceMotion) 0f else phase.value
            val amplitude = size.height * (0.015f + strength * 0.16f)

            // A broad, low-opacity blue pass supplies the soft beam halo without a blur effect.
            drawLine(
                color = Color(0xFF348EFF).copy(alpha = 0.075f + strength * 0.045f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 6f,
            )
            // The fine, bright energy filament anchors the otherwise translucent wave.
            drawLine(
                color = Color(0xFF348EFF).copy(alpha = 0.24f + strength * 0.16f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 2.4f,
            )
            drawLine(
                color = waveformColor.copy(alpha = 0.44f + strength * 0.22f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 0.8f,
            )

            for (strand in 0 until WAVEFORM_STRAND_COUNT) {
                val path = paths[strand]
                path.reset()

                for (sample in 0..WAVEFORM_SAMPLE_COUNT) {
                    val xRatio = sample.toFloat() / WAVEFORM_SAMPLE_COUNT
                    val centred = (xRatio - 0.5f) / 0.34f
                    val envelope = exp(-(centred * centred))
                    val carrier = sin(
                        xRatio * PI.toFloat() * (3.15f + strand * 0.18f) +
                            phaseValue * 1.04f + strand * 0.92f,
                    )
                    val detail = sin(
                        xRatio * PI.toFloat() * 5.4f +
                            phaseValue * 0.58f + strand * 1.27f,
                    ) * 0.22f
                    val fold = 0.56f + 0.44f * sin(
                        xRatio * PI.toFloat() * 2.6f +
                            phaseValue * 0.34f + strand * 0.38f,
                    )
                    val y = centerY + (carrier + detail) * amplitude * envelope * fold
                    val x = xRatio * size.width

                    if (sample == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }

                val color = strandColors[strand]
                // Two low-opacity passes create the luminous, refracted edge without a costly
                // blur layer or changing the Liquid Glass material behind this view.
                drawPath(
                    path = path,
                    color = color.copy(alpha = 0.075f + strength * 0.055f),
                    style = Stroke(width = 4.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path = path,
                    color = color.copy(alpha = 0.42f + strength * 0.28f),
                    style = Stroke(width = 0.82f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // Sparse, deterministic glints suggest the fine particles in the second reference.
            // They stay restrained in the pill and become visible only as the user speaks.
            for (particle in 0 until 13) {
                val xRatio = ((particle * 7) % 13 + 0.5f) / 13f
                val centred = (xRatio - 0.5f) / 0.34f
                val envelope = exp(-(centred * centred))
                val y = centerY + sin(
                    xRatio * PI.toFloat() * 4.2f + phaseValue * 1.12f + particle * 0.8f,
                ) * amplitude * envelope
                val alpha = (0.045f + strength * 0.26f) * envelope
                drawCircle(
                    color = particleColors[particle % particleColors.size].copy(alpha = alpha),
                    radius = 0.42f + (particle % 3) * 0.16f,
                    center = Offset(xRatio * size.width, y),
                )
            }
        }
    }
}

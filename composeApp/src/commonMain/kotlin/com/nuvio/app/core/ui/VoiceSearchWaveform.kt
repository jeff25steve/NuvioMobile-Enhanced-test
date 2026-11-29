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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val WAVEFORM_STRAND_COUNT = 4
private const val WAVEFORM_SAMPLE_COUNT = 52
private const val WAVEFORM_PARTICLE_COUNT = 137

/**
 * A compact audio-reactive 2.5D ribbon surface inspired by the supplied Siri-style references.
 *
 * Four translucent filled ribbons cross around a luminous filament. Surface shading, a bright
 * upper rim, a dark underside and dynamic draw ordering create the sense of a folded light ribbon
 * without a heavyweight 3D scene or a full-layer post-processing pass.
 *
 * The recogniser supplies an amplitude envelope, not a frequency spectrum; the geometry responds
 * only to that real level and its smoothed presentation value.
 */
@Composable
internal fun VoiceSearchWaveform(
    level: StateFlow<Float>,
    onCancel: (() -> Unit)? = null,
    accessibilityDescription: String = "Voice search active. Say a movie or TV show title.",
    modifier: Modifier = Modifier,
) {
    // Keep microphone updates isolated to this small leaf rather than invalidating the whole bar.
    val currentLevel by level.collectAsStateWithLifecycle()
    val reduceMotion = systemReduceMotionEnabled
    val waveformColor = MaterialTheme.nuvio.colors.accent
    val latestLevel by rememberUpdatedState(currentLevel)
    val animatedLevel = remember { mutableFloatStateOf(0f) }

    // Match iOS's exponential follower rather than restarting a fixed-duration tween for every
    // microphone callback. The follower is frame-rate independent and reads the latest level.
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            animatedLevel.floatValue = latestLevel.coerceIn(0f, 1f)
        } else {
            var previousFrame = withFrameNanos { it }
            while (true) {
                val frameTime = withFrameNanos { it }
                val deltaSeconds = (
                    (frameTime - previousFrame).toDouble() / 1_000_000_000.0
                ).toFloat()
                previousFrame = frameTime
                animatedLevel.floatValue = smoothVoiceSearchAudioLevel(
                    currentLevel = animatedLevel.floatValue,
                    targetLevel = latestLevel,
                    deltaSeconds = deltaSeconds,
                )
            }
        }
    }
    LaunchedEffect(currentLevel, reduceMotion) {
        if (reduceMotion) {
            animatedLevel.floatValue = currentLevel.coerceIn(0f, 1f)
        }
    }

    // The phase runs only while the listening surface is composed. Reduce Motion freezes it.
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

    val strandColors = remember(waveformColor) {
        listOf(
            waveformColor,
            Color(0xFF65DFFF),
            Color(0xFF9A89FF),
            Color(0xFFF0A0DC),
        )
    }
    val particleColors = remember(strandColors) {
        strandColors + Color(0xFFFFC66C)
    }
    val ribbonSurfaceBrushes = remember(strandColors) {
        strandColors.map { tint ->
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = 0.48f),
                    0.28f to tint.copy(alpha = 0.44f),
                    0.63f to tint.copy(alpha = 0.22f),
                    1f to Color(0xFF02091D).copy(alpha = 0.76f),
                ),
            )
        }
    }
    val bloomStroke = remember {
        Stroke(width = 5.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val undersideStroke = remember {
        Stroke(width = 1.05f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val specularStroke = remember {
        Stroke(width = 1.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val filamentStroke = remember {
        Stroke(width = 0.58f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    // Reuse all geometry buffers across frames; only the small path coordinates change.
    val ribbonPaths = remember { Array(WAVEFORM_STRAND_COUNT) { Path() } }
    val upperEdgePaths = remember { Array(WAVEFORM_STRAND_COUNT) { Path() } }
    val lowerEdgePaths = remember { Array(WAVEFORM_STRAND_COUNT) { Path() } }
    val centerPaths = remember { Array(WAVEFORM_STRAND_COUNT) { Path() } }
    val centers = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val halfWidths = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val ribbonDepths = remember { FloatArray(WAVEFORM_STRAND_COUNT) }
    val ribbonDrawOrder = remember { IntArray(WAVEFORM_STRAND_COUNT) { it } }
    val ribbonEnvelopeSamples = remember { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) }
    val particleXPositions = remember {
        FloatArray(WAVEFORM_PARTICLE_COUNT) { particle ->
            (((particle * 17) % WAVEFORM_PARTICLE_COUNT) + 0.5f) / WAVEFORM_PARTICLE_COUNT
        }
    }
    val particleStrands = remember {
        IntArray(WAVEFORM_PARTICLE_COUNT) { it % WAVEFORM_STRAND_COUNT }
    }
    val particleSamples = remember {
        IntArray(WAVEFORM_PARTICLE_COUNT) { particle ->
            (particleXPositions[particle] * WAVEFORM_SAMPLE_COUNT).toInt()
                .coerceIn(0, WAVEFORM_SAMPLE_COUNT)
        }
    }
    val particleRows = remember {
        IntArray(WAVEFORM_PARTICLE_COUNT) { (it % 7) - 3 }
    }
    val particleEnvelopes = remember {
        FloatArray(WAVEFORM_PARTICLE_COUNT) { particle ->
            voiceSearchParticleEnvelope(particleXPositions[particle])
        }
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
            .semantics { contentDescription = accessibilityDescription },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.width(96.dp).height(30.dp)) {
            val centerY = size.height * 0.5f
            val inputLevel = animatedLevel.floatValue.coerceIn(0f, 1f)
            val strength = voiceSearchRibbonStrength(inputLevel)
            val phaseValue = if (reduceMotion) 0f else phase.value
            val sampleStep = size.width / WAVEFORM_SAMPLE_COUNT

            // The packet envelope depends only on x and phase, so calculate it once per frame.
            fillVoiceSearchRibbonEnvelopeSamples(phaseValue, ribbonEnvelopeSamples)

            // Populate matching normalized ribbon samples before building any closed surfaces.
            for (strand in 0 until WAVEFORM_STRAND_COUNT) {
                ribbonDepths[strand] = fillVoiceSearchRibbonSamples(
                    inputStrength = strength,
                    strand = strand,
                    phase = phaseValue,
                    envelopeSamples = ribbonEnvelopeSamples,
                    centerSamples = centers[strand],
                    halfWidthSamples = halfWidths[strand],
                )
            }

            // Stable insertion sort uses the remembered order buffer; no List/iterator allocation
            // is needed in this continuously animated leaf.
            for (index in 1 until WAVEFORM_STRAND_COUNT) {
                val key = ribbonDrawOrder[index]
                var cursor = index - 1
                while (cursor >= 0 && ribbonDepths[ribbonDrawOrder[cursor]] > ribbonDepths[key]) {
                    ribbonDrawOrder[cursor + 1] = ribbonDrawOrder[cursor]
                    cursor--
                }
                ribbonDrawOrder[cursor + 1] = key
            }

            // The blue energy filament remains visible when speech is quiet.
            drawLine(
                color = Color(0xFF348EFF).copy(alpha = 0.11f + strength * 0.07f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 6.2f,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Screen,
            )
            drawLine(
                color = Color(0xFF348EFF).copy(alpha = 0.28f + strength * 0.18f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 2.1f,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Screen,
            )
            drawLine(
                color = Color.White.copy(alpha = 0.24f + strength * 0.22f),
                start = Offset(size.width * 0.24f, centerY),
                end = Offset(size.width * 0.76f, centerY),
                strokeWidth = 0.62f,
                cap = StrokeCap.Round,
                blendMode = BlendMode.Screen,
            )

            // Draw the rear-most ribbon first; the changing order gives crossings an over/under cue.
            for (orderIndex in 0 until WAVEFORM_STRAND_COUNT) {
                val strand = ribbonDrawOrder[orderIndex]
                val surface = ribbonPaths[strand]
                val upper = upperEdgePaths[strand]
                val lower = lowerEdgePaths[strand]
                val centerPath = centerPaths[strand]
                surface.rewind()
                upper.rewind()
                lower.rewind()
                centerPath.rewind()

                val centerSamples = centers[strand]
                val thicknessSamples = halfWidths[strand]

                for (sample in 0..WAVEFORM_SAMPLE_COUNT) {
                    val previous = (sample - 1).coerceAtLeast(0)
                    val next = (sample + 1).coerceAtMost(WAVEFORM_SAMPLE_COUNT)
                    val span = (next - previous).coerceAtLeast(1) * sampleStep
                    val slope = (centerSamples[next] - centerSamples[previous]) *
                        size.height / span
                    val inverseLength = 1f / sqrt(1f + slope * slope)
                    val halfWidthPx = thicknessSamples[sample] * size.height
                    val x = sample * sampleStep
                    val y = centerSamples[sample] * size.height
                    val normalX = -slope * inverseLength
                    val normalY = inverseLength

                    // Offset in the local normal direction so the ribbon retains surface width
                    // even where the strand is steeply folded.
                    val upperX = x - normalX * halfWidthPx
                    val upperY = y - normalY * halfWidthPx
                    val lowerX = x + normalX * halfWidthPx
                    val lowerY = y + normalY * halfWidthPx

                    if (sample == 0) {
                        surface.moveTo(upperX, upperY)
                        upper.moveTo(upperX, upperY)
                        lower.moveTo(lowerX, lowerY)
                        centerPath.moveTo(x, y)
                    } else {
                        surface.lineTo(upperX, upperY)
                        upper.lineTo(upperX, upperY)
                        lower.lineTo(lowerX, lowerY)
                        centerPath.lineTo(x, y)
                    }
                }
                for (sample in WAVEFORM_SAMPLE_COUNT downTo 0) {
                    val previous = (sample - 1).coerceAtLeast(0)
                    val next = (sample + 1).coerceAtMost(WAVEFORM_SAMPLE_COUNT)
                    val span = (next - previous).coerceAtLeast(1) * sampleStep
                    val slope = (centers[strand][next] - centers[strand][previous]) *
                        size.height / span
                    val inverseLength = 1f / sqrt(1f + slope * slope)
                    val halfWidthPx = halfWidths[strand][sample] * size.height
                    val x = sample * sampleStep
                    val y = centers[strand][sample] * size.height
                    val lowerX = x + (-slope * inverseLength) * halfWidthPx
                    val lowerY = y + inverseLength * halfWidthPx
                    surface.lineTo(lowerX, lowerY)
                }
                surface.close()

                val tint = strandColors[strand]
                // Soft outline bloom, then the translucent shaded ribbon body.
                drawPath(
                    path = surface,
                    color = tint.copy(alpha = 0.075f + strength * 0.085f),
                    style = bloomStroke,
                    blendMode = BlendMode.Screen,
                )
                drawPath(path = surface, brush = ribbonSurfaceBrushes[strand])

                // The lower contour reads as a shaded underside; the upper contour catches light.
                drawPath(
                    path = lower,
                    color = Color(0xFF02091D).copy(alpha = 0.76f + strength * 0.16f),
                    style = undersideStroke,
                )
                drawPath(
                    path = upper,
                    color = Color.White.copy(alpha = 0.36f + strength * 0.32f),
                    style = specularStroke,
                    blendMode = BlendMode.Screen,
                )
                drawPath(
                    path = centerPath,
                    color = tint.copy(alpha = 0.30f + strength * 0.32f),
                    style = filamentStroke,
                    blendMode = BlendMode.Screen,
                )
            }

            // A denser deterministic veil follows the full beam, with varied depth rows.
            for (particle in 0 until WAVEFORM_PARTICLE_COUNT) {
                val xRatio = particleXPositions[particle]
                val strand = particleStrands[particle]
                val sample = particleSamples[particle]
                val envelope = particleEnvelopes[particle]
                val row = particleRows[particle]
                val ripple = sin(phaseValue * 2f + particle * 2.31f)
                val y = centers[strand][sample] * size.height +
                    row * (0.006f + strength * 0.017f) * size.height * envelope +
                    ripple * (0.002f + strength * 0.007f) * size.height * envelope
                val shimmer = (0.46f + 0.54f * ripple).coerceIn(0f, 1f)
                val alpha = (0.025f + strength * 0.31f) * envelope * shimmer
                val radius = 0.42f + (particle % 4) * 0.16f
                val tint = particleColors[particle % particleColors.size]

                drawCircle(
                    color = tint.copy(alpha = alpha),
                    radius = radius,
                    center = Offset(xRatio * size.width, y),
                    blendMode = BlendMode.Screen,
                )
                if (particle % 13 == 0 && strength > 0.08f) {
                    drawLine(
                        color = Color.White.copy(alpha = alpha * 0.48f),
                        start = Offset(xRatio * size.width - radius * 1.8f, y),
                        end = Offset(xRatio * size.width + radius * 1.8f, y),
                        strokeWidth = 0.48f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen,
                    )
                }
            }
        }
    }
}

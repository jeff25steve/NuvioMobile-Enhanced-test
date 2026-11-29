package com.nuvio.app.core.ui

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
import kotlin.math.sin
import kotlin.math.sqrt

private const val WAVEFORM_STRAND_COUNT = 4
private const val WAVEFORM_SAMPLE_COUNT = 52
private const val WAVEFORM_PARTICLE_COUNT = 137
private const val WAVEFORM_DEPTH_BUCKET_COUNT = 8
private const val WAVEFORM_FRAME_INTERVAL_NANOS = 33_333_333L
private const val WAVEFORM_MAX_FRAME_DELTA_NANOS = 66_666_666L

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

    // Both platforms render this accent at a 30 Hz target. Compose still receives display
    // vsyncs through withFrameNanos, but drawing state is published only every 33.33 ms.
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            phase.floatValue = 0f
            animatedLevel.floatValue = latestLevel.coerceIn(0f, 1f)
        } else {
            var previousUpdateNanos = withFrameNanos { it }
            while (true) {
                val frameTimeNanos = withFrameNanos { it }
                val elapsedSinceUpdate = frameTimeNanos - previousUpdateNanos
                if (elapsedSinceUpdate < WAVEFORM_FRAME_INTERVAL_NANOS) continue

                previousUpdateNanos = frameTimeNanos
                val boundedDeltaNanos = elapsedSinceUpdate.coerceAtMost(
                    WAVEFORM_MAX_FRAME_DELTA_NANOS,
                )
                val deltaSeconds = boundedDeltaNanos.toFloat() / 1_000_000_000f
                animatedLevel.floatValue = smoothVoiceSearchAudioLevel(
                    currentLevel = animatedLevel.floatValue,
                    targetLevel = latestLevel,
                    deltaSeconds = deltaSeconds,
                )
                phase.floatValue = (
                    phase.floatValue + deltaSeconds * (2f * PI.toFloat() / 4.8f)
                ) % (2f * PI.toFloat())
            }
        }
    }
    LaunchedEffect(currentLevel, reduceMotion) {
        if (reduceMotion) {
            animatedLevel.floatValue = currentLevel.coerceIn(0f, 1f)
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
                0f to Color.White.copy(alpha = 0.48f),
                0.28f to tint.copy(alpha = 0.44f),
                0.63f to tint.copy(alpha = 0.22f),
                1f to Color(0xFF02091D).copy(alpha = 0.76f),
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

    // Reuse depth-bucket paths and sample coordinates; local ordering changes at each crossing.
    val depthPathCount = WAVEFORM_STRAND_COUNT * WAVEFORM_DEPTH_BUCKET_COUNT
    val depthSurfacePaths = remember { Array(depthPathCount) { Path() } }
    val depthUpperPaths = remember { Array(depthPathCount) { Path() } }
    val depthLowerPaths = remember { Array(depthPathCount) { Path() } }
    val depthCenterPaths = remember { Array(depthPathCount) { Path() } }
    val centers = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val halfWidths = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val upperXs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val upperYs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val lowerXs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
    val lowerYs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_COUNT + 1) } }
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
            val phaseValue = if (reduceMotion) 0f else phase.floatValue
            val sampleStep = size.width / WAVEFORM_SAMPLE_COUNT

            // The packet envelope depends only on x and phase, so calculate it once per frame.
            fillVoiceSearchRibbonEnvelopeSamples(phaseValue, ribbonEnvelopeSamples)

            // Clear the reusable depth buckets before rebuilding this frame's local ribbon strips.
            for (pathIndex in 0 until depthPathCount) {
                depthSurfacePaths[pathIndex].rewind()
                depthUpperPaths[pathIndex].rewind()
                depthLowerPaths[pathIndex].rewind()
                depthCenterPaths[pathIndex].rewind()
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

            // Every short ribbon segment receives its own local depth bucket. This permits a
            // strand to pass behind one neighbour and in front of another later in the same frame.
            for (strand in 0 until WAVEFORM_STRAND_COUNT) {
                fillVoiceSearchRibbonSamples(
                    inputStrength = strength,
                    strand = strand,
                    phase = phaseValue,
                    envelopeSamples = ribbonEnvelopeSamples,
                    centerSamples = centers[strand],
                    halfWidthSamples = halfWidths[strand],
                )

                val centerSamples = centers[strand]
                val thicknessSamples = halfWidths[strand]
                val topX = upperXs[strand]
                val topY = upperYs[strand]
                val bottomX = lowerXs[strand]
                val bottomY = lowerYs[strand]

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
                    topX[sample] = x + slope * inverseLength * halfWidthPx
                    topY[sample] = y - inverseLength * halfWidthPx
                    bottomX[sample] = x - slope * inverseLength * halfWidthPx
                    bottomY[sample] = y + inverseLength * halfWidthPx
                }

                for (sample in 0 until WAVEFORM_SAMPLE_COUNT) {
                    val progress = (sample + 0.5f) / WAVEFORM_SAMPLE_COUNT
                    val depth = voiceSearchRibbonDepth(progress, strand, phaseValue)
                    val depthBucket = (
                        (depth + 1f) * 0.5f * WAVEFORM_DEPTH_BUCKET_COUNT
                    ).toInt().coerceIn(0, WAVEFORM_DEPTH_BUCKET_COUNT - 1)
                    val pathIndex = depthBucket * WAVEFORM_STRAND_COUNT + strand

                    depthSurfacePaths[pathIndex].apply {
                        moveTo(topX[sample], topY[sample])
                        lineTo(topX[sample + 1], topY[sample + 1])
                        lineTo(bottomX[sample + 1], bottomY[sample + 1])
                        lineTo(bottomX[sample], bottomY[sample])
                        close()
                    }
                    depthUpperPaths[pathIndex].apply {
                        moveTo(topX[sample], topY[sample])
                        lineTo(topX[sample + 1], topY[sample + 1])
                    }
                    depthLowerPaths[pathIndex].apply {
                        moveTo(bottomX[sample], bottomY[sample])
                        lineTo(bottomX[sample + 1], bottomY[sample + 1])
                    }
                    depthCenterPaths[pathIndex].apply {
                        moveTo(sample * sampleStep, centerSamples[sample] * size.height)
                        lineTo(
                            (sample + 1) * sampleStep,
                            centerSamples[sample + 1] * size.height,
                        )
                    }
                }
            }

            // Eight ordered buckets keep draw calls bounded while resolving local crossings.
            for (depthBucket in 0 until WAVEFORM_DEPTH_BUCKET_COUNT) {
                for (strand in 0 until WAVEFORM_STRAND_COUNT) {
                    val pathIndex = depthBucket * WAVEFORM_STRAND_COUNT + strand
                    val tint = strandColors[strand]
                    val upper = depthUpperPaths[pathIndex]
                    drawPath(
                        path = depthSurfacePaths[pathIndex],
                        color = tint.copy(alpha = 0.075f + strength * 0.085f),
                        style = bloomStroke,
                        blendMode = BlendMode.Screen,
                    )
                    drawPath(
                        path = depthSurfacePaths[pathIndex],
                        brush = ribbonSurfaceBrushes[strand],
                    )
                    drawPath(
                        path = depthLowerPaths[pathIndex],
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
                        path = depthCenterPaths[pathIndex],
                        color = tint.copy(alpha = 0.30f + strength * 0.32f),
                        style = filamentStroke,
                        blendMode = BlendMode.Screen,
                    )
                }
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

package com.nuvio.app.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

private const val WAVEFORM_STRAND_COUNT = 4
private const val WAVEFORM_PARTICLE_COUNT = 137
private const val WAVEFORM_DEPTH_BUCKET_COUNT = 8
private const val WAVEFORM_SAMPLE_BUFFER_SIZE = VOICE_SEARCH_WAVEFORM_MAX_SAMPLE_COUNT + 1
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
    presentationScale: Float,
    navigationExpanded: Boolean,
    onCancel: (() -> Unit)? = null,
    accessibilityDescription: String = "Voice search active. Say a movie or TV show title.",
    transcript: String = "",
    modifier: Modifier = Modifier,
) {
    val reduceMotion = systemReduceMotionEnabled
    val waveformColor = MaterialTheme.nuvio.colors.accent
    val presentation = remember(presentationScale, navigationExpanded) {
        voiceSearchWaveformPresentation(presentationScale, isExpanded = navigationExpanded)
    }
    val animatedLevel = remember { mutableFloatStateOf(0f) }

    // Sample the latest conflated audio value on the visual clock instead of collecting every
    // recogniser callback into Compose State. This keeps audio delivery from driving recomposition.
    // The frame coroutine is composition-scoped and switches to 30 Hz as the pill compacts.
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(level, reduceMotion, presentation.frameIntervalNanos) {
        // Reduced motion is event-driven: freeze the travelling phase and draw only when the
        // recogniser reports a new level. Do not keep a frame-clock coroutine invalidating the
        // Canvas at 60 Hz while the visual is intentionally static.
        if (!voiceSearchWaveformUsesContinuousFrameClock(reduceMotion)) {
            level.collect { value ->
                animatedLevel.floatValue = value.coerceIn(0f, 1f)
            }
            return@LaunchedEffect
        }

        var previousUpdateNanos = withFrameNanos { it }
        var nextUpdateDeadlineNanos = previousUpdateNanos + presentation.frameIntervalNanos
        while (true) {
            val frameTimeNanos = withFrameNanos { it }
            if (frameTimeNanos < nextUpdateDeadlineNanos) continue

            val elapsedSinceUpdate = frameTimeNanos - previousUpdateNanos
            previousUpdateNanos = frameTimeNanos
            // Keep the requested cadence on 90 Hz panels too: advance the deadline by the
            // number of elapsed periods rather than restarting a full interval at each vsync.
            val missedIntervals = (frameTimeNanos - nextUpdateDeadlineNanos) /
                presentation.frameIntervalNanos + 1L
            nextUpdateDeadlineNanos += missedIntervals * presentation.frameIntervalNanos

            val boundedDeltaNanos = elapsedSinceUpdate.coerceAtMost(
                WAVEFORM_MAX_FRAME_DELTA_NANOS,
            )
            val deltaSeconds = boundedDeltaNanos.toFloat() / 1_000_000_000f
            animatedLevel.floatValue = smoothVoiceSearchAudioLevel(
                currentLevel = animatedLevel.floatValue,
                targetLevel = level.value,
                deltaSeconds = deltaSeconds,
            )
            val nextPhase = (
                phase.floatValue + deltaSeconds * (2f * PI.toFloat() / 4.8f)
            ) % (2f * PI.toFloat())
            phase.floatValue = voiceSearchWaveformAnimationPhase(nextPhase, reduceMotion)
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
    // Cache colour-only shaders; moving packet positions are supplied to draw calls.
    val packetGlowBrushes = remember(strandColors) {
        strandColors.map { tint ->
            Brush.radialGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = 0.18f),
                    0.24f to tint.copy(alpha = 0.16f),
                    0.62f to tint.copy(alpha = 0.055f),
                    1f to Color.Transparent,
                ),
            )
        }
    }
    val upperGlassReflectionBrush = remember {
        Brush.horizontalGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.24f to Color(0xFF72CFFF).copy(alpha = 0.035f),
                0.5f to Color.White.copy(alpha = 0.16f),
                0.76f to Color(0xFF72CFFF).copy(alpha = 0.035f),
                1f to Color.Transparent,
            ),
        )
    }
    val lowerGlassReflectionBrush = remember {
        Brush.horizontalGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.28f to Color(0xFF8C9CFF).copy(alpha = 0.025f),
                0.5f to Color(0xFFB4E9FF).copy(alpha = 0.11f),
                0.72f to Color(0xFF8C9CFF).copy(alpha = 0.025f),
                1f to Color.Transparent,
            ),
        )
    }
    val ribbonSurfaceBrushes = remember(strandColors) {
        strandColors.map { tint ->
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = 0.92f),
                    0.16f to tint.copy(alpha = 0.88f),
                    0.34f to Color.White.copy(alpha = 0.42f),
                    0.54f to tint.copy(alpha = 0.56f),
                    0.82f to Color(0xFF07152F).copy(alpha = 0.88f),
                    1f to Color(0xFF020612).copy(alpha = 0.98f),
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
    val ribbonShadowStroke = remember {
        Stroke(width = 6.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val upperBloomStroke = remember {
        Stroke(width = 3.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    // Reuse depth-bucket paths and sample coordinates; local ordering changes at each crossing.
    val depthPathCount = WAVEFORM_STRAND_COUNT * WAVEFORM_DEPTH_BUCKET_COUNT
    val depthSurfacePaths = remember { Array(depthPathCount) { Path() } }
    val depthUpperPaths = remember { Array(depthPathCount) { Path() } }
    val depthLowerPaths = remember { Array(depthPathCount) { Path() } }
    val depthCenterPaths = remember { Array(depthPathCount) { Path() } }
    val depthGlintPaths = remember { Array(depthPathCount) { Path() } }
    val depthGlintIntensities = remember { FloatArray(depthPathCount) }
    val centers = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) } }
    val halfWidths = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) } }
    val upperXs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) } }
    val upperYs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) } }
    val lowerXs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) } }
    val lowerYs = remember { Array(WAVEFORM_STRAND_COUNT) { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) } }
    val ribbonEnvelopeSamples = remember { FloatArray(WAVEFORM_SAMPLE_BUFFER_SIZE) }
    val particleXPositions = remember {
        FloatArray(WAVEFORM_PARTICLE_COUNT) { particle ->
            (((particle * 17) % WAVEFORM_PARTICLE_COUNT) + 0.5f) / WAVEFORM_PARTICLE_COUNT
        }
    }
    val particleStrands = remember {
        IntArray(WAVEFORM_PARTICLE_COUNT) { it % WAVEFORM_STRAND_COUNT }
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
            .fillMaxWidth()
            .fillMaxHeight()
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
        Canvas(Modifier.fillMaxSize()) {
            val sampleCount = presentation.sampleCount
            val centerY = size.height * 0.5f
            val inputLevel = animatedLevel.floatValue.coerceIn(0f, 1f)
            val strength = voiceSearchRibbonStrength(inputLevel)
            val phaseValue = if (reduceMotion) 0f else phase.floatValue
            val sampleStep = size.width / sampleCount

            // The packet envelope depends only on x and phase, so calculate it once per frame.
            fillVoiceSearchRibbonEnvelopeSamples(
                phase = phaseValue,
                envelopeSamples = ribbonEnvelopeSamples,
                sampleCount = sampleCount,
            )

            // Clear the reusable depth buckets before rebuilding this frame's local ribbon strips.
            val activeDepthBucketCount = presentation.depthBucketCount
            val activeDepthPathCount = activeDepthBucketCount * WAVEFORM_STRAND_COUNT
            for (pathIndex in 0 until activeDepthPathCount) {
                depthGlintIntensities[pathIndex] = 0f
                depthSurfacePaths[pathIndex].rewind()
                depthUpperPaths[pathIndex].rewind()
                depthLowerPaths[pathIndex].rewind()
                depthCenterPaths[pathIndex].rewind()
                depthGlintPaths[pathIndex].rewind()
            }


            // Real microphone energy illuminates the glass before it reaches the ribbon surface.
            val packetGlowRadius = size.height * (0.34f + strength * 0.28f)
            for (packet in 0 until 3) {
                val packetX = voiceSearchPacketCenter(packet, phaseValue) * size.width
                val packetProgress = packetX / size.width.coerceAtLeast(1f)
                val light = voiceSearchGlassLightIntensity(inputLevel, packetProgress, phaseValue)
                if (light > 0.012f) {
                    drawCircle(
                        brush = packetGlowBrushes[packet % packetGlowBrushes.size],
                        radius = packetGlowRadius,
                        center = Offset(packetX, centerY),
                        alpha = light * 0.78f,
                        blendMode = BlendMode.Screen,
                    )
                }

                val reflection = voiceSearchGlassReflectionEnvelope(
                    packetProgress,
                    phaseValue,
                    inputLevel,
                )
                if (reflection > 0.015f) {
                    val halfSpan = size.width * 0.105f
                    val startX = (packetX - halfSpan).coerceAtLeast(0f)
                    val endX = (packetX + halfSpan).coerceAtMost(size.width)
                    drawLine(
                        brush = upperGlassReflectionBrush,
                        start = Offset(startX, size.height * 0.16f),
                        end = Offset(endX, size.height * 0.16f),
                        strokeWidth = (size.height * 0.055f).coerceAtLeast(0.7f),
                        alpha = reflection * 0.9f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen,
                    )
                    drawLine(
                        brush = lowerGlassReflectionBrush,
                        start = Offset(startX, size.height * 0.84f),
                        end = Offset(endX, size.height * 0.84f),
                        strokeWidth = (size.height * 0.04f).coerceAtLeast(0.6f),
                        alpha = reflection * 0.68f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen,
                    )
                }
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
                    sampleCount = sampleCount,
                )

                val centerSamples = centers[strand]
                val thicknessSamples = halfWidths[strand]
                val topX = upperXs[strand]
                val topY = upperYs[strand]
                val bottomX = lowerXs[strand]
                val bottomY = lowerYs[strand]

                for (sample in 0..sampleCount) {
                    val previous = (sample - 1).coerceAtLeast(0)
                    val next = (sample + 1).coerceAtMost(sampleCount)
                    val previousProgress = previous.toFloat() / sampleCount
                    val nextProgress = next.toFloat() / sampleCount
                    val previousDepth = voiceSearchRibbonDepth(previousProgress, strand, phaseValue)
                    val nextDepth = voiceSearchRibbonDepth(nextProgress, strand, phaseValue)
                    val previousY = centerSamples[previous] + previousDepth * 0.012f
                    val nextY = centerSamples[next] + nextDepth * 0.012f
                    val span = (next - previous).coerceAtLeast(1) * sampleStep
                    // Derive the surface normal from the final parallax-adjusted centreline,
                    // not the pre-projection curve, so bevels remain perpendicular to the mesh.
                    val slope = (nextY - previousY) * size.height / span
                    val inverseLength = 1f / sqrt(1f + slope * slope)
                    val sampleProgress = sample.toFloat() / sampleCount
                    val sampleDepth = voiceSearchRibbonDepth(sampleProgress, strand, phaseValue)
                    val perspective = voiceSearchRibbonPerspective(sampleDepth)
                    val halfWidthPx = thicknessSamples[sample] * size.height * perspective
                    val x = sample * sampleStep
                    val y = (centerSamples[sample] + sampleDepth * 0.012f) * size.height
                    topX[sample] = x + slope * inverseLength * halfWidthPx
                    topY[sample] = y - inverseLength * halfWidthPx
                    bottomX[sample] = x - slope * inverseLength * halfWidthPx
                    bottomY[sample] = y + inverseLength * halfWidthPx
                }

                for (sample in 0 until sampleCount) {
                    val progress = (sample + 0.5f) / sampleCount
                    val depth = voiceSearchRibbonDepth(progress, strand, phaseValue)
                    val depthBucket = (
                        (depth + 1f) * 0.5f * activeDepthBucketCount
                    ).toInt().coerceIn(0, activeDepthBucketCount - 1)
                    val pathIndex = depthBucket * WAVEFORM_STRAND_COUNT + strand
                    val previous = (sample - 1).coerceAtLeast(0)
                    val next = (sample + 2).coerceAtMost(sampleCount)
                    val tangentSpan = (next - previous).coerceAtLeast(1) * sampleStep
                    val previousDepth = voiceSearchRibbonDepth(
                        previous.toFloat() / sampleCount,
                        strand,
                        phaseValue,
                    )
                    val nextDepth = voiceSearchRibbonDepth(
                        next.toFloat() / sampleCount,
                        strand,
                        phaseValue,
                    )
                    val tangentSlope = (
                        centerSamples[next] + nextDepth * 0.012f -
                            centerSamples[previous] - previousDepth * 0.012f
                        ) * size.height / tangentSpan
                    val specular = voiceSearchRibbonSpecular(tangentSlope, depth, strand)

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
                        val startDepth = voiceSearchRibbonDepth(
                            sample.toFloat() / sampleCount,
                            strand,
                            phaseValue,
                        )
                        val endDepth = voiceSearchRibbonDepth(
                            (sample + 1f) / sampleCount,
                            strand,
                            phaseValue,
                        )
                        moveTo(
                            sample * sampleStep,
                            (centerSamples[sample] + startDepth * 0.012f) * size.height,
                        )
                        lineTo(
                            (sample + 1) * sampleStep,
                            (centerSamples[sample + 1] + endDepth * 0.012f) * size.height,
                        )
                    }
                    if (specular > 0.075f) {
                        depthGlintIntensities[pathIndex] = maxOf(
                            depthGlintIntensities[pathIndex],
                            specular,
                        )
                        depthGlintPaths[pathIndex].apply {
                            moveTo(topX[sample], topY[sample])
                            lineTo(topX[sample + 1], topY[sample + 1])
                        }
                    }
                }
            }

            // Compact navigation uses four buckets; expanded navigation restores all eight.
            for (depthBucket in 0 until activeDepthBucketCount) {
                for (strand in 0 until WAVEFORM_STRAND_COUNT) {
                    val pathIndex = depthBucket * WAVEFORM_STRAND_COUNT + strand
                    val tint = strandColors[strand]
                    val upper = depthUpperPaths[pathIndex]
                    // The offset dark contour is the cast shadow beneath the ribbon. It
                    // separates overlapping strands and makes the crossings read as depth.
                    drawPath(
                        path = depthCenterPaths[pathIndex],
                        color = Color(0xFF01040D).copy(alpha = 0.34f + strength * 0.22f),
                        style = ribbonShadowStroke,
                    )
                    drawPath(
                        path = depthSurfacePaths[pathIndex],
                        color = tint.copy(alpha = 0.11f + strength * 0.13f),
                        style = bloomStroke,
                        blendMode = BlendMode.Screen,
                    )
                    drawPath(
                        path = depthSurfacePaths[pathIndex],
                        brush = ribbonSurfaceBrushes[strand],
                    )
                    drawPath(
                        path = depthLowerPaths[pathIndex],
                        color = Color(0xFF02091D).copy(alpha = 0.84f + strength * 0.12f),
                        style = undersideStroke,
                    )
                    // A soft bevel bloom plus a narrow white reflection create a glossy,
                    // rounded edge instead of the flat neon outline of a stroked path.
                    drawPath(
                        path = upper,
                        color = tint.copy(alpha = 0.42f + strength * 0.30f),
                        style = upperBloomStroke,
                        blendMode = BlendMode.Screen,
                    )
                    drawPath(
                        path = upper,
                        color = Color.White.copy(alpha = 0.52f + strength * 0.36f),
                        style = specularStroke,
                        blendMode = BlendMode.Screen,
                    )
                    drawPath(
                        path = depthCenterPaths[pathIndex],
                        color = tint.copy(alpha = 0.30f + strength * 0.32f),
                        style = filamentStroke,
                        blendMode = BlendMode.Screen,
                    )
                    // Glints are emitted only by camera-facing, gently oriented surface facets.
                    // Their discontinuous placement makes the ribbon read as a curved material,
                    // not a uniformly outlined neon stroke.
                    val glintIntensity = depthGlintIntensities[pathIndex]
                    if (glintIntensity > 0f) {
                        drawPath(
                            path = depthGlintPaths[pathIndex],
                            color = Color.White.copy(
                                alpha = (0.12f + strength * 0.72f) * glintIntensity,
                            ),
                            style = Stroke(width = 0.9f + glintIntensity * 0.8f, cap = StrokeCap.Round),
                            blendMode = BlendMode.Screen,
                        )
                    }
                }
            }

            // A denser deterministic veil follows the full beam, with varied depth rows.
            for (particle in 0 until presentation.particleCount) {
                // Select evenly across the cached full-density veil so compact mode remains airy
                // instead of stacking all 196 particles into a narrow capsule.
                val sourceParticle = (
                    particle * WAVEFORM_PARTICLE_COUNT / presentation.particleCount
                ).coerceIn(0, WAVEFORM_PARTICLE_COUNT - 1)
                val xRatio = particleXPositions[sourceParticle]
                val strand = particleStrands[sourceParticle]
                val sample = (xRatio * sampleCount).toInt().coerceIn(0, sampleCount)
                val envelope = particleEnvelopes[sourceParticle]
                val row = particleRows[sourceParticle]
                val ripple = sin(phaseValue * 2f + particle * 2.31f)
                val particleDepth = voiceSearchRibbonDepth(xRatio, strand, phaseValue)
                val perspective = voiceSearchRibbonPerspective(particleDepth)
                val y = centers[strand][sample] * size.height +
                    row * (0.008f + strength * 0.022f) * size.height * envelope +
                    ripple * (0.003f + strength * 0.009f) * size.height * envelope
                val shimmer = (0.46f + 0.54f * ripple).coerceIn(0f, 1f)
                val alpha = (0.045f + strength * 0.42f) * envelope * shimmer *
                    (0.68f + perspective * 0.32f)
                val radius = (0.58f + (particle % 4) * 0.20f) * perspective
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
        if (transcript.isNotBlank()) {
            Text(
                text = transcript,
                modifier = Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

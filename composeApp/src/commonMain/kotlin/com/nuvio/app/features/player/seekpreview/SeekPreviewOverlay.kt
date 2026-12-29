package com.nuvio.app.features.player.seekpreview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.player.formatPlaybackTime
import kotlin.math.roundToInt

private val PreviewShape = RoundedCornerShape(10.dp)
private val TimeShape = RoundedCornerShape(6.dp)
private val TargetTimeSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 13.sp)

// The overlay itself is only as tall as the seek bar. Bound the image by the
// window height instead, so portrait clips cannot cover most of a short player.
internal fun seekPreviewImageSize(
    trackWidthPx: Int,
    windowHeightPx: Int,
    density: Float,
    aspectRatio: Float,
): IntSize {
    val widthLimit = (trackWidthPx * 0.20f).coerceIn(124f * density, 164f * density)
        .coerceAtMost(trackWidthPx.toFloat())
    val heightLimit = if (windowHeightPx > 0) {
        minOf(108f * density, windowHeightPx * 0.23f)
    } else {
        108f * density
    }
    val width = minOf(widthLimit, heightLimit * aspectRatio)
    return IntSize(width.roundToInt(), (width / aspectRatio).roundToInt())
}

@Composable
internal fun SeekPreviewOverlay(
    controller: SeekPreviewController?,
    active: Boolean,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    gap: Dp = 8.dp,
) {
    if (controller == null || durationMs <= 0L) return
    if (active && !controller.isUnavailable) {
        DisposableEffect(controller) {
            onDispose { controller.endScrub() }
        }
        SideEffect(controller, positionMs, durationMs) {
            controller.request(positionMs, durationMs)
        }
    }
    SideEffect(controller) {
        controller.warmUp(positionMs, durationMs)
    }

    Layout(
        modifier = modifier,
        content = {
            AnimatedVisibility(
                visible = active,
                enter = fadeIn(tween(120)) + scaleIn(
                    initialScale = 0.9f,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                    animationSpec = tween(120),
                ),
                exit = fadeOut(tween(160)) + scaleOut(
                    targetScale = 0.9f,
                    transformOrigin = TransformOrigin(0.5f, 1f),
                    animationSpec = tween(160),
                ),
            ) {
                SeekPreviewBubble(frame = controller.frame, positionMs = positionMs)
            }
        },
    ) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(Constraints(maxWidth = constraints.maxWidth))
        val width = constraints.maxWidth
        layout(width, constraints.maxHeight) {
            if (placeable == null) return@layout
            val fraction = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val x = (fraction * width - placeable.width / 2f).roundToInt()
                .coerceIn(0, (width - placeable.width).coerceAtLeast(0))
            placeable.place(x, -placeable.height - gap.roundToPx())
        }
    }
}

@Composable
private fun SeekPreviewBubble(frame: SeekPreviewFrame?, positionMs: Long) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // Keep the seek target in place even when a stream cannot supply pictures.
        if (frame != null) {
            SeekPreviewImage(
                frame = frame,
                approximate = !isSeekPreviewFrameWithinDistance(
                    frame.positionMs, positionMs, MaxCachedPreviewDistanceMs,
                ),
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            text = formatPlaybackTime(positionMs),
            style = MaterialTheme.nuvioTypeScale.labelSm.copy(fontWeight = FontWeight.SemiBold),
            autoSize = TargetTimeSize,
            maxLines = 1,
            color = Color.White,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.8f), TimeShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SeekPreviewImage(frame: SeekPreviewFrame, approximate: Boolean) {
    val window = LocalWindowInfo.current
    val aspectRatio = seekPreviewDisplayAspectRatio(frame.bitmap.width, frame.bitmap.height)
    Box(
        modifier = Modifier
            .layout { measurable, constraints ->
                val size = seekPreviewImageSize(constraints.maxWidth, window.containerSize.height, density, aspectRatio)
                val image = measurable.measure(Constraints.fixed(size.width, size.height))
                layout(image.width, image.height) { image.place(0, 0) }
            }
            .clip(PreviewShape)
            .background(Color.Black)
            .border(1.5.dp, Color.White.copy(alpha = 0.9f), PreviewShape),
    ) {
        Image(
            bitmap = frame.bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.Medium,
            modifier = Modifier.matchParentSize(),
        )
        if (approximate) ApproximateFrameTime(frame.positionMs)
    }
}

@Composable
internal fun ApproximateFrameTime(frameMs: Long) {
    val style = MaterialTheme.nuvioTypeScale.labelSm.copy(fontSize = 10.sp, color = Color.White)
    Layout(
        modifier = Modifier
            .padding(5.dp)
            .background(Color.Black.copy(alpha = 0.8f), TimeShape)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        content = {
            Text("≈ ${formatPlaybackTime(frameMs)}", style = style, maxLines = 1)
            Text("≈", style = style, maxLines = 1)
        },
    ) { measurables, constraints ->
        // Never truncate the time to a different, plausible-looking timestamp.
        val full = measurables[0].measure(Constraints())
        val label = if (full.width <= constraints.maxWidth && full.height <= constraints.maxHeight) {
            full
        } else {
            measurables[1].measure(constraints)
        }
        layout(label.width, label.height) { label.place(0, 0) }
    }
}

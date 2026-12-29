package com.nuvio.app.features.home.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Scale
import com.nuvio.app.core.ui.focusedAlignment
import com.nuvio.app.core.ui.rememberBackdropFocusState
import kotlin.math.abs
import kotlin.math.roundToInt

private data class ArtworkDimensions(val widthPx: Float, val heightPx: Float)
private class RetainedArtworkSize(var value: HeroPrefetchSize?)

internal data class HomeHeroArtworkTransform(
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
)

// Inlined into graphicsLayer, so drawing frames allocate no transform object.
// The data class wrapper below is only for direct regression tests.
internal inline fun <T> withHomeHeroArtworkTransform(
    frame: HeroArtworkGeometry,
    widthPx: Float,
    viewportHeightPx: Float,
    motion: HomeHeroMotionProfile,
    pageOffset: Float,
    scrollOffsetPx: Float,
    apply: (scale: Float, translationX: Float, translationY: Float) -> T,
): T {
    if (!widthPx.isFinite() || widthPx <= 0f || !frame.heightPx.isFinite() ||
        frame.heightPx <= 0f || !viewportHeightPx.isFinite() || viewportHeightPx <= 0f
    ) {
        return apply(1f, 0f, 0f)
    }
    val scale = (motion.artworkSwipeScale(pageOffset) *
        motion.scrollScale(scrollOffsetPx, viewportHeightPx)).coerceAtMost(frame.maxMotionScale)
    if (scale <= 1f) return apply(1f, 0f, 0f)
    // graphicsLayer scales around its centre. Derive the available margin
    // from the ACTUAL capped scale rather than the requested parallax zoom.
    val marginX = widthPx * (scale - 1f) / 2f
    val marginY = frame.heightPx * (scale - 1f) / 2f
    return apply(
        scale,
        (motion.artworkSwipeOffsetFraction(pageOffset) * widthPx).coerceIn(-marginX, marginX),
        motion.scrollTranslationY(scrollOffsetPx, viewportHeightPx).coerceIn(-marginY, marginY),
    )
}

internal fun homeHeroArtworkTransform(
    frame: HeroArtworkGeometry,
    widthPx: Float,
    viewportHeightPx: Float,
    motion: HomeHeroMotionProfile,
    pageOffset: Float,
    scrollOffsetPx: Float,
): HomeHeroArtworkTransform = withHomeHeroArtworkTransform(
    frame, widthPx, viewportHeightPx, motion, pageOffset, scrollOffsetPx,
    ::HomeHeroArtworkTransform,
)

/**
 * One page's static artwork, independently of trailer availability. The
 * request has exactly the same URL, pixel size and Scale as adjacent-page
 * prefetch. Its measured drawing band may change after the painter reveals
 * the intrinsic aspect, but this never changes the request or loads an
 * alternate image. Keep the existing source selection in HomeHeroSection.
 */
@Composable
internal fun HomeHeroArtwork(
    artworkUrl: String?,
    title: String,
    active: Boolean,
    isCardStyle: Boolean,
    isTablet: Boolean,
    heroWidthPx: Float,
    heroHeightPx: Float,
    decodeSize: HeroPrefetchSize?,
    motion: HomeHeroMotionProfile,
    pageOffset: () -> Float,
    scrollOffsetPx: () -> Float,
    backdropColor: () -> Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalPlatformContext.current
    // A transient zero-size measurement must not discard an otherwise valid
    // same-artwork request. Carry only the last committed size for this URL.
    val retainedSize = remember(context, artworkUrl) { RetainedArtworkSize(decodeSize) }
    val requestSize = decodeSize ?: retainedSize.value
    SideEffect { if (decodeSize != null) retainedSize.value = decodeSize }
    val model = remember(context, artworkUrl, requestSize) {
        if (artworkUrl.isNullOrBlank() || requestSize == null) null else {
            ImageRequest.Builder(context)
                .data(artworkUrl)
                .size(requestSize.widthPx, requestSize.heightPx)
                .scale(Scale.FILL)
                .build()
        }
    }
    val focus = rememberBackdropFocusState(artworkUrl)
    var dimensions by remember(artworkUrl) { mutableStateOf<ArtworkDimensions?>(null) }
    val frame = heroArtworkGeometry(
        viewportWidthPx = heroWidthPx,
        viewportHeightPx = heroHeightPx,
        imageWidthPx = dimensions?.widthPx ?: 0f,
        imageHeightPx = dimensions?.heightPx ?: 0f,
        adaptiveBandEnabled = !isCardStyle,
    )
    val imageReady = dimensions != null
    // Compose rounds the explicit height to physical pixels. End the fade on
    // that exact same pixel so fractional-density layouts leave no seam.
    val bandHeightPx = frame.heightPx.roundToInt().coerceAtLeast(0)
    val frameHeight = with(LocalDensity.current) { bandHeightPx.toFloat().toDp() }
    val fallbackAlignment = if (isTablet) Alignment.TopCenter else Alignment.Center
    val artworkAlignment = focus.focusedAlignment(
        fallback = fallbackAlignment,
        animate = motion != HomeHeroMotionProfile.REDUCED,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val offset = pageOffset()
                val visibility = (1f - abs(if (offset.isFinite()) offset else 0f)).coerceIn(0f, 1f)
                alpha = if (active) visibility else if (visibility > 0f) 1f else 0f
            }
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {})
            .drawWithCache {
                val fadeStart = frame.fadeStartPx
                if (fadeStart == null || size.width <= 0f || size.height <= 0f) {
                    onDrawWithContent { drawContent() }
                } else {
                    val end = bandHeightPx.toFloat().coerceAtMost(size.height)
                    val start = fadeStart.coerceIn(0f, end)
                    val backdrop = backdropColor()
                    val brush = if (end > start) Brush.verticalGradient(
                        colors = listOf(backdrop.copy(alpha = 0f), backdrop),
                        startY = start,
                        endY = end,
                    ) else null
                    onDrawWithContent {
                        drawContent()
                        // The gradient is page-owned and follows the exact
                        // band end, including when two pages crossfade.
                        if (brush != null) {
                            drawRect(brush, Offset(0f, start), Size(size.width, end - start))
                        }
                        if (end < size.height) {
                            drawRect(backdrop, Offset(0f, end), Size(size.width, size.height - end))
                        }
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(frameHeight)
                .clipToBounds(),
        ) {
            AsyncImage(
                model = model,
                contentDescription = title,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // A loaded painter may be drawn before the next layout.
                    // Never reveal the old deep crop for that first frame.
                    alpha = if (imageReady) 1f else 0f
                    withHomeHeroArtworkTransform(
                        frame = frame,
                        widthPx = heroWidthPx,
                        viewportHeightPx = heroHeightPx,
                        motion = motion,
                        pageOffset = pageOffset(),
                        scrollOffsetPx = scrollOffsetPx(),
                    ) { scale, x, y ->
                        scaleX = scale
                        scaleY = scale
                        translationX = x
                        translationY = y
                    }
                },
                alignment = artworkAlignment,
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val image = state.result.image
                    dimensions = ArtworkDimensions(image.width.toFloat(), image.height.toFloat())
                    focus.onImageLoaded(image)
                },
                onError = {
                    dimensions = null
                    focus.onImageFailed()
                },
            )
        }
    }
}

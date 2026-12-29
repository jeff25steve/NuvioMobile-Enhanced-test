package com.nuvio.app.features.home.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.BitmapImage
import coil3.Image
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.asPainter
import coil3.request.ImageRequest
import coil3.size.Scale
import com.kyant.backdrop.isRenderEffectSupported
import com.nuvio.app.core.ui.focusedAlignment
import com.nuvio.app.core.ui.rememberBackdropFocusState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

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
    // Retain the already valid same-source image through a decode-size resize;
    // a different URL/context gets a new state holder and cannot publish an
    // old continuation. The next actual success replaces the bitmap atomically.
    var loadedImage by remember(context, artworkUrl) { mutableStateOf<Image?>(null) }
    val image = loadedImage
    // Only an already-decoded, shareable bitmap can be drawn twice without
    // duplicating a decoder or mutable animation. On unsupported platforms,
    // keep the original full-height crop instead of showing an unblurred copy.
    val canExtend = !isCardStyle && !isTablet && image is BitmapImage &&
        image.shareable && isRenderEffectSupported()
    val frame = heroArtworkGeometry(
        viewportWidthPx = heroWidthPx,
        viewportHeightPx = heroHeightPx,
        imageWidthPx = image?.width?.toFloat() ?: 0f,
        imageHeightPx = image?.height?.toFloat() ?: 0f,
        adaptiveBandEnabled = canExtend,
    )
    val imageReady = image != null
    val density = LocalDensity.current
    // Compose rounds the explicit height to physical pixels. End the fade on
    // that exact same pixel so fractional-density layouts leave no seam.
    val bandHeightPx = frame.heightPx.roundToInt().coerceAtLeast(0)
    val renderFrame = frame.copy(
        heightPx = bandHeightPx.toFloat(),
        fadeStartPx = frame.fadeStartPx?.let { bandHeightPx.toFloat() * (it / frame.heightPx) },
    )
    val frameHeight = with(density) { bandHeightPx.toFloat().toDp() }
    val continuation = heroArtworkContinuationLayout(
        frame = renderFrame,
        viewportWidthPx = heroWidthPx,
        viewportHeightPx = heroHeightPx,
        maxDrawWidthPx = with(density) { 96.dp.toPx() },
        maxDrawHeightPx = with(density) { 160.dp.toPx() },
    )
    val continuationPainter = if (continuation != null && image is BitmapImage && image.shareable) {
        // Coil's BitmapImage.asPainter wraps the same decoded bitmap; no new
        // ImageRequest, image decode, full-size bitmap copy or pixel sampling.
        remember(context, image) { image.asPainter(context) }
    } else null
    val fallbackAlignment = if (isTablet) Alignment.TopCenter else Alignment.Center
    val artworkAlignment = focus.focusedAlignment(
        fallback = fallbackAlignment,
        animate = motion != HomeHeroMotionProfile.REDUCED,
    )
    // The blurred texture uses the same final focus but never re-records
    // its small blur layer on every focus tween frame.
    val ambientAlignment = if (continuationPainter != null) {
        focus.focusedAlignment(fallbackAlignment, animate = false)
    } else fallbackAlignment

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val offset = pageOffset()
                val visibility = (1f - abs(if (offset.isFinite()) offset else 0f)).coerceIn(0f, 1f)
                alpha = if (active) visibility else if (visibility > 0f) 1f else 0f
            }
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {})
            .drawWithContent {
                val offset = pageOffset()
                // Neighbour requests remain warmed, but a fully hidden page
                // does not record/draw its ambient continuation layer.
                if (active || (offset.isFinite() && abs(offset) < 1f)) drawContent()
            },
    ) {
        if (continuation != null && continuationPainter != null && image != null) {
            HomeHeroAmbientContinuation(
                painter = continuationPainter,
                frame = renderFrame,
                continuation = continuation,
                sourceAspect = image.width.toFloat() / image.height.toFloat(),
                heroWidthPx = heroWidthPx,
                alignment = ambientAlignment,
                backdropColor = backdropColor,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(frameHeight)
                .graphicsLayer {
                    clip = true
                    if (continuationPainter != null) compositingStrategy = CompositingStrategy.Offscreen
                }
                .then(
                    if (continuationPainter != null) {
                        Modifier.drawWithCache {
                            val start = (renderFrame.fadeStartPx ?: size.height).coerceIn(0f, size.height)
                            val end = (renderFrame.fadeEndPx ?: size.height).coerceIn(start, size.height)
                            val mask = if (end > start) Brush.verticalGradient(
                                0f to Color.Black,
                                0.25f to Color.Black.copy(alpha = heroArtworkSharpAlpha(0.25f)),
                                0.5f to Color.Black.copy(alpha = heroArtworkSharpAlpha(0.5f)),
                                0.75f to Color.Black.copy(alpha = heroArtworkSharpAlpha(0.75f)),
                                1f to Color.Transparent,
                                startY = start,
                                endY = end,
                            ) else null
                            onDrawWithContent {
                                drawContent()
                                // Only this sharp band is the offscreen mask.
                                // Clear its bottom to the actual page-owned
                                // ambient texture, not an opaque theme block.
                                if (mask != null) drawRect(mask, blendMode = BlendMode.DstIn)
                            }
                        }
                    } else Modifier,
                ),
        ) {
            AsyncImage(
                model = model,
                // Both card backdrop and full-bleed title already name this media.
                // The scene is decorative; exposing it repeats the title to screen readers.
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // A loaded painter may be drawn before the next layout.
                    // Never reveal the old deep crop for that first frame.
                    alpha = if (imageReady) 1f else 0f
                    withHomeHeroArtworkTransform(
                        frame = renderFrame,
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
                    loadedImage = image
                    focus.onImageLoaded(image)
                },
                onError = {
                    loadedImage = null
                    focus.onImageFailed()
                },
            )
        }
    }
}

/**
 * A small, soft extension of the *bottom* of the existing photograph.
 * The overlap preserves the interior scene texture as the sharp image
 * fades before its bottom edge; below it, mirror/extend that same strip.
 * The full-size hero never gets a second sharp image or full-size blur.
 */
@Composable
private fun HomeHeroAmbientContinuation(
    painter: Painter,
    frame: HeroArtworkGeometry,
    continuation: HeroArtworkContinuationLayout,
    sourceAspect: Float,
    heroWidthPx: Float,
    alignment: Alignment,
    backdropColor: () -> Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val smallWidthPx = ceil(continuation.drawSize.widthPx).coerceAtLeast(1f)
    val smallHeightPx = ceil(continuation.drawSize.heightPx).coerceAtLeast(1f)
    val smallWidth = with(density) { smallWidthPx.toDp() }
    val smallHeight = with(density) { smallHeightPx.toDp() }
    val regionHeight = with(density) { continuation.heightPx.toDp() }
    val upScale = continuation.drawSize.scale
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(regionHeight)
            .clipToBounds()
            .drawWithCache {
                val backdrop = backdropColor().copy(alpha = 1f)
                val wash = Brush.verticalGradient(
                    0f to backdrop.copy(alpha = 0.30f),
                    0.35f to backdrop.copy(alpha = 0.40f),
                    0.65f to backdrop.copy(alpha = 0.66f),
                    0.84f to backdrop.copy(alpha = 0.86f),
                    1f to backdrop,
                )
                onDrawWithContent {
                    drawRect(backdrop)
                    drawContent()
                    drawRect(wash)
                }
            },
        // The small layer scales in physical coordinates from x=0. RTL
        // changes focal alignment, not the physical origin of this layer.
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        Box(
            modifier = Modifier
                .size(smallWidth, smallHeight)
                .graphicsLayer {
                    // The blur works on this bounded small layer; only its
                    // already-soft result is uniformly enlarged to the hero.
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = upScale
                    scaleY = upScale
                }
                .blur(24.dp / upScale)
                .drawWithCache {
                    val bandHeight = frame.heightPx
                    val imageWidth = maxOf(heroWidthPx, bandHeight * sourceAspect)
                    val imageSize = IntSize(imageWidth.roundToInt().coerceAtLeast(1), bandHeight.roundToInt().coerceAtLeast(1))
                    val viewportSize = IntSize(heroWidthPx.roundToInt().coerceAtLeast(1), bandHeight.roundToInt().coerceAtLeast(1))
                    val horizontal = alignment.align(imageSize, viewportSize, layoutDirection).x
                    val lowScaleX = size.width / heroWidthPx
                    val drawWidth = imageWidth * lowScaleX
                    val overlapHeight = size.height * (continuation.overlapHeightPx / continuation.heightPx)
                    val stripFraction = continuation.tailSourceFraction
                    val overlapImageHeight = overlapHeight / stripFraction
                    val mirroredHeight = size.height * (continuation.mirroredHeightPx / continuation.heightPx)
                    val mirrorImageHeight = mirroredHeight / stripFraction
                    val tailTop = (overlapHeight + mirroredHeight).coerceAtMost(size.height)
                    val tailFraction = continuation.tailSourceFraction
                    val tailHeight = size.height - tailTop
                    val x = horizontal * lowScaleX
                    onDrawBehind {
                        // Draw just the bottom strip at the same focused
                        // horizontal crop, so the sharp band blends naturally.
                        clipRect(bottom = overlapHeight) {
                            translate(x, -overlapImageHeight * continuation.sourceStartFraction) {
                                with(painter) { draw(Size(drawWidth, overlapImageHeight)) }
                            }
                        }
                        // Reflect the same interior strip into the remaining region.
                        // All draws are clipped and defocused at the bounded
                        // small size; no second recognisable face or raw image.
                        if (mirroredHeight > 0f) {
                            clipRect(top = overlapHeight, bottom = tailTop) {
                                translate(x, overlapHeight + mirrorImageHeight * continuation.sourceEndFraction) {
                                    scale(1f, -1f, pivot = Offset.Zero) {
                                        with(painter) { draw(Size(drawWidth, mirrorImageHeight)) }
                                    }
                                }
                            }
                        }
                        // A narrow black bottom edge must not become a whole
                        // screen of darkness. Continue the reflected upper
                        // edge into the remaining region using only a small
                        // contiguous texture strip, with the same seam row.
                        if (tailHeight > 0f && tailFraction > 0f) {
                            val tailImageHeight = tailHeight / tailFraction
                            clipRect(top = tailTop) {
                                translate(x, tailTop - tailImageHeight * continuation.sourceStartFraction) {
                                    with(painter) { draw(Size(drawWidth, tailImageHeight)) }
                                }
                            }
                        }
                    }
                },
        )
    }
}

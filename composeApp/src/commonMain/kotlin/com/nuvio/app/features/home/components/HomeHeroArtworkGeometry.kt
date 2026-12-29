package com.nuvio.app.features.home.components

/**
 * Frame a wide scene within a tall hero without changing the hero's layout or
 * stretching artwork. Any space below [heightPx] belongs to the existing
 * hero background. [fadeStartPx], when present, is where the renderer begins
 * blending the artwork into that background; finish the fade at [heightPx].
 *
 * Dimensions all use the same physical-pixel units. The image dimensions
 * come from the already-loaded painter (not URL heuristics or another fetch).
 */
internal data class HeroArtworkGeometry(
    val heightPx: Float,
    val visibleWidthFraction: Float?,
    val fadeStartPx: Float?,
    val maxMotionScale: Float,
)

private const val MinimumRestSceneWidth = 0.60
private const val MinimumMovingSceneWidth = 0.55
private const val MaximumMotionScale = 1.08
private const val FadeFraction = 0.30

internal fun heroArtworkGeometry(
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    imageWidthPx: Float,
    imageHeightPx: Float,
    adaptiveBandEnabled: Boolean,
): HeroArtworkGeometry {
    if (!viewportWidthPx.validDimension() || !viewportHeightPx.validDimension()) {
        return HeroArtworkGeometry(0f, null, null, 1f)
    }
    if (!imageWidthPx.validDimension() || !imageHeightPx.validDimension()) {
        return HeroArtworkGeometry(viewportHeightPx, null, null, 1f)
    }

    // Only wide artwork needs the portrait-safe framing. Preserve cards,
    // portrait posters, and their existing viewport/vertical framing.
    val width = viewportWidthPx.toDouble()
    val height = viewportHeightPx.toDouble()
    val aspect = imageWidthPx.toDouble() / imageHeightPx.toDouble()
    val adapt = adaptiveBandEnabled && aspect >= 1.0
    val bandHeight = if (adapt) {
        minOf(height, width / (aspect * MinimumRestSceneWidth))
    } else {
        height
    }
    val widthFraction = minOf(1.0, width / (bandHeight * aspect))
    // Motion cannot magnify a heavily cropped scene further. The caller must
    // also bound translation by the available margin; scale 1 means no margin.
    val maxMotionScale = if (adapt) {
        (widthFraction / MinimumMovingSceneWidth).coerceIn(1.0, MaximumMotionScale)
    } else {
        1.0
    }
    // A clamped band is never a black bar: fade its final 30% to the same
    // backdrop/theme color used in the existing hero, then keep that color
    // through the metadata region. Use the existing fade if the band fills.
    val fadeStartPx = if (bandHeight < height) {
        (bandHeight * (1.0 - FadeFraction)).toFloat()
    } else {
        null
    }
    return HeroArtworkGeometry(
        heightPx = bandHeight.toFloat(),
        visibleWidthFraction = widthFraction.toFloat(),
        fadeStartPx = fadeStartPx,
        maxMotionScale = maxMotionScale.toFloat(),
    )
}

/** A stable reserved title slot and a uniformly fitted raster within it. */
internal data class HeroLogoGeometry(
    val reservedWidthPx: Float,
    val reservedHeightPx: Float,
    val imageWidthPx: Float,
    val imageHeightPx: Float,
)

internal fun heroLogoGeometry(
    contentWidthPx: Float,
    preferredWidthFraction: Float,
    maxHeightPx: Float,
    imageWidthPx: Float,
    imageHeightPx: Float,
    isTablet: Boolean,
): HeroLogoGeometry {
    if (!contentWidthPx.validDimension() || !maxHeightPx.validDimension() ||
        !preferredWidthFraction.validDimension()
    ) {
        return HeroLogoGeometry(0f, 0f, 0f, 0f)
    }
    val widthFraction = preferredWidthFraction.coerceAtMost(if (isTablet) 0.58f else 0.62f)
    val reservedWidth = contentWidthPx * widthFraction
    if (!imageWidthPx.validDimension() || !imageHeightPx.validDimension()) {
        // Keep the reservation stable during loading; the text fallback must
        // independently measure its accessible type rather than be clipped.
        return HeroLogoGeometry(reservedWidth, maxHeightPx, 0f, 0f)
    }
    val sourceWidth = imageWidthPx.toDouble()
    val sourceHeight = imageHeightPx.toDouble()
    val scale = minOf(1.0, reservedWidth / sourceWidth, maxHeightPx / sourceHeight)
    return HeroLogoGeometry(
        reservedWidthPx = reservedWidth,
        reservedHeightPx = maxHeightPx,
        imageWidthPx = (sourceWidth * scale).toFloat(),
        imageHeightPx = (sourceHeight * scale).toFloat(),
    )
}

private fun Float.validDimension(): Boolean = isFinite() && this > 0f

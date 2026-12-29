package com.nuvio.app.features.home.components

/**
 * Frame a wide scene within a tall hero without changing the hero's layout or
 * stretching the sharp artwork. [fadeStartPx], when present, is where the
 * renderer begins blending into the same-artwork ambient continuation;
 * finish the blend at [heightPx] and carry the soft extension below it.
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

private const val PreferredRestSceneWidth = 0.60
private const val MinimumOrdinarySceneWidth = 0.50
private const val MinimumOrdinaryMovingWidth = 0.48
private const val PreferredSharpBandFraction = 0.70
private const val MaximumMotionScale = 1.08
private const val FadeFraction = 0.36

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
    // Prefer a taller sharp picture on ordinary phone backdrops. Protect
    // progressively more composition as the source approaches a panorama:
    // 50% minimum at 1.8:1, up to 60% at 2.4:1. The ambient continuation,
    // not increasingly deep crop, supplies the remaining visual height.
    val protectedWidth = MinimumOrdinarySceneWidth +
        (PreferredRestSceneWidth - MinimumOrdinarySceneWidth) *
        ((aspect - 1.8) / 0.6).coerceIn(0.0, 1.0)
    val bandHeight = if (adapt) {
        minOf(
            height,
            maxOf(width / (aspect * PreferredRestSceneWidth), height * PreferredSharpBandFraction),
            width / (aspect * protectedWidth),
        )
    } else {
        height
    }
    val widthFraction = minOf(1.0, width / (bandHeight * aspect))
    // Motion cannot magnify a heavily cropped scene further. The caller must
    // also bound translation by the available margin; scale 1 means no margin.
    val maxMotionScale = if (adapt) {
        (widthFraction / maxOf(MinimumOrdinaryMovingWidth, protectedWidth - 0.05))
            .coerceIn(1.0, MaximumMotionScale)
    } else {
        1.0
    }
    // The renderer blends the final 36% of a shortened sharp band into
    // its same-artwork ambient continuation. Full-height frames retain
    // their existing fade and never need a second drawing layer.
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


/** Uniform low-resolution draw size for the soft continuation only. */
internal data class HeroArtworkContinuationSize(
    val widthPx: Float,
    val heightPx: Float,
    val scale: Float,
)

internal fun heroArtworkContinuationSize(
    widthPx: Float,
    heightPx: Float,
    maxWidthPx: Float,
    maxHeightPx: Float,
): HeroArtworkContinuationSize? {
    if (!widthPx.validDimension() || !heightPx.validDimension() ||
        !maxWidthPx.validDimension() || !maxHeightPx.validDimension()
    ) return null
    val scale = maxOf(1.0, widthPx.toDouble() / maxWidthPx, heightPx.toDouble() / maxHeightPx)
    val drawWidth = (widthPx / scale).toFloat()
    val drawHeight = (heightPx / scale).toFloat()
    val drawScale = scale.toFloat()
    if (!drawWidth.validDimension() || !drawHeight.validDimension() || !drawScale.validDimension()) return null
    return HeroArtworkContinuationSize(drawWidth, drawHeight, drawScale)
}

/** Geometry for blending the sharp band into a mirrored bottom-texture continuation. */
internal data class HeroArtworkContinuationLayout(
    val startPx: Float,
    val overlapHeightPx: Float,
    val mirroredHeightPx: Float,
    val tailHeightPx: Float,
    val sourceStartFraction: Float,
    val drawSize: HeroArtworkContinuationSize,
) {
    val heightPx: Float get() = overlapHeightPx + mirroredHeightPx + tailHeightPx
    val tailSourceFraction: Float get() = minOf(0.12f, 1f - sourceStartFraction)

    /** Source row mapping of the three contiguous drawing regions. */
    fun sourceFractionAt(yPx: Float): Float {
        val y = if (yPx.isFinite()) yPx.coerceIn(0f, heightPx) else 0f
        val strip = 1f - sourceStartFraction
        return when {
            y <= overlapHeightPx -> sourceStartFraction + strip * (y / overlapHeightPx)
            y <= overlapHeightPx + mirroredHeightPx ->
                1f - strip * ((y - overlapHeightPx) / mirroredHeightPx)
            tailHeightPx > 0f -> sourceStartFraction + tailSourceFraction *
                ((y - overlapHeightPx - mirroredHeightPx) / tailHeightPx)
            else -> sourceStartFraction
        }
    }
}

internal fun heroArtworkContinuationLayout(
    frame: HeroArtworkGeometry,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    maxDrawWidthPx: Float,
    maxDrawHeightPx: Float,
): HeroArtworkContinuationLayout? {
    val start = frame.fadeStartPx ?: return null
    val band = frame.heightPx
    if (!start.validDimension() || !band.validDimension() ||
        start >= band || !viewportHeightPx.validDimension() || band >= viewportHeightPx
    ) return null
    val overlap = band - start
    val availableBelow = viewportHeightPx - band
    // Reflect the lower edge near its natural scale, not a screenful of
    // potentially black overscan. The remaining soft tail continues the
    // reflected upper edge with a local texture strip and theme wash.
    val mirrored = minOf(availableBelow, overlap * 1.5f)
    val tail = availableBelow - mirrored
    val drawSize = heroArtworkContinuationSize(
        viewportWidthPx,
        overlap + mirrored + tail,
        maxDrawWidthPx,
        maxDrawHeightPx,
    ) ?: return null
    return HeroArtworkContinuationLayout(
        startPx = start,
        overlapHeightPx = overlap,
        mirroredHeightPx = mirrored,
        tailHeightPx = tail,
        sourceStartFraction = start / band,
        drawSize = drawSize,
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

package com.nuvio.app.features.home.components

import kotlin.math.roundToInt

/**
 * Frame a wide scene within a tall hero without changing the hero's layout or
 * stretching the sharp artwork. [fadeStartPx], when present, is where the
 * renderer begins blending into the same-artwork ambient continuation;
 * finish the blend at [fadeEndPx] before the image's lower edge, then carry
 * the soft extension below it.
 *
 * Dimensions all use the same physical-pixel units. The image dimensions
 * come from the already-loaded painter (not URL heuristics or another fetch).
 */
internal data class HeroArtworkGeometry(
    val heightPx: Float,
    val visibleWidthFraction: Float?,
    val fadeStartPx: Float?,
    val maxMotionScale: Float,
) {
    val fadeEndPx: Float? get() = fadeStartPx?.let { heightPx * 0.86f }
}

private const val PreferredRestSceneWidth = 0.60
private const val MinimumOrdinarySceneWidth = 0.50
private const val MinimumOrdinaryMovingWidth = 0.48
private const val PreferredSharpBandFraction = 0.70
private const val MinimumPanoramicBandFraction = 0.55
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
    // Prefer a taller sharp picture on ordinary phone backdrops. Target
    // progressively more composition width as the source approaches a
    // panorama: 50% at 1.8:1, up to 60% at 2.4:1, unless preserving a
    // meaningful sharp-picture height requires a deliberate crop.
    val panorama = ((aspect - 1.8) / 0.6).coerceIn(0.0, 1.0)
    val protectedWidth = MinimumOrdinarySceneWidth +
        (PreferredRestSceneWidth - MinimumOrdinarySceneWidth) * panorama
    val bandHeight = if (adapt) {
        // A very wide source must not shrink to a shallow announcement
        // banner. Introduce a 55%-of-viewport floor only toward panoramas,
        // with no further motion crop when the floor exceeds width protection.
        minOf(height, maxOf(
            minOf(
                maxOf(width / (aspect * PreferredRestSceneWidth), height * PreferredSharpBandFraction),
                width / (aspect * protectedWidth),
            ),
            height * MinimumPanoramicBandFraction * panorama,
        ))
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
    // Begin blending into the same-artwork ambient continuation at 64%
    // of the shortened band. Full-height frames retain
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
    val sourceEndFraction: Float get() = minOf(0.76f, sourceStartFraction + 0.12f)
    val tailSourceFraction: Float get() = sourceEndFraction - sourceStartFraction

    /** Source row mapping of the three contiguous drawing regions. */
    fun sourceFractionAt(yPx: Float): Float {
        val y = if (yPx.isFinite()) yPx.coerceIn(0f, heightPx) else 0f
        val strip = tailSourceFraction
        return when {
            y <= overlapHeightPx -> sourceStartFraction + strip * (y / overlapHeightPx)
            y <= overlapHeightPx + mirroredHeightPx ->
                sourceEndFraction - strip * ((y - overlapHeightPx) / mirroredHeightPx)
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
    // Reflect a narrow interior strip, not the potentially black lower
    // edge. The remaining tail continues from the same reflection row.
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

// Keep the read budget shared between the slot admission and actual loaded raster.
internal const val MAX_LOGO_RASTER_DIMENSION = 1024
private const val MAX_LOGO_RASTER_PIXELS = 512 * 1024

internal fun heroLogoRasterWithinReadBudget(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && width <= MAX_LOGO_RASTER_DIMENSION &&
        height <= MAX_LOGO_RASTER_DIMENSION && width.toLong() * height <= MAX_LOGO_RASTER_PIXELS

internal data class HeroLogoPresentation(
    val widthFraction: Float,
    val heightDp: Float,
    val originalPhoneLogo: Boolean,
)

/**
 * Restore the original phone wordmark proportions only where the measured hero
 * has room, including the existing compact metadata and accessibility rules.
 * Keep the former bounded reservation if the larger requested raster would
 * exceed the existing optical-read budget instead of falling back to plain text.
 */
internal fun heroLogoPresentation(
    contentWidthPx: Float,
    preferredWidthFraction: Float,
    density: Float,
    fontScale: Float,
    heroHeightDp: Float,
    isTablet: Boolean,
    compactMeta: Boolean,
): HeroLogoPresentation {
    val wideFraction = heroLogoWidthFraction(preferredWidthFraction, isTablet, originalPhoneLogo = true)
    val wideWidthPx = contentWidthPx * wideFraction
    val wideHeightPx = 90f * density
    val originalPhoneLogo = !isTablet && !compactMeta && heroHeightDp.isFinite() && heroHeightDp >= 460f &&
        fontScale.isFinite() && fontScale > 0f && fontScale < 1.3f &&
        wideWidthPx.validDimension() && wideHeightPx.validDimension() &&
        heroLogoRasterWithinReadBudget(wideWidthPx.roundToInt(), wideHeightPx.roundToInt())
    val heightDp = when {
        isTablet -> 96f
        heroHeightDp < 460f -> 70f
        originalPhoneLogo -> 90f
        else -> 80f
    }
    return HeroLogoPresentation(
        widthFraction = heroLogoWidthFraction(preferredWidthFraction, isTablet, originalPhoneLogo),
        heightDp = heightDp,
        originalPhoneLogo = originalPhoneLogo,
    )
}

private fun heroLogoWidthFraction(preferred: Float, isTablet: Boolean, originalPhoneLogo: Boolean): Float =
    preferred.coerceAtMost(if (isTablet) 0.58f else if (originalPhoneLogo) 0.76f else 0.62f)

internal fun heroLogoGeometry(
    contentWidthPx: Float,
    preferredWidthFraction: Float,
    maxHeightPx: Float,
    imageWidthPx: Float,
    imageHeightPx: Float,
    isTablet: Boolean,
    originalPhoneLogo: Boolean = false,
): HeroLogoGeometry {
    if (!contentWidthPx.validDimension() || !maxHeightPx.validDimension() ||
        !preferredWidthFraction.validDimension()
    ) {
        return HeroLogoGeometry(0f, 0f, 0f, 0f)
    }
    val widthFraction = heroLogoWidthFraction(preferredWidthFraction, isTablet, originalPhoneLogo)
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

/** Smooth endpoint opacity, shared by the sharp mask and its pure test. */
internal fun heroArtworkSharpAlpha(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return 1f - t * t * (3f - 2f * t)
}

private fun Float.validDimension(): Boolean = isFinite() && this > 0f
